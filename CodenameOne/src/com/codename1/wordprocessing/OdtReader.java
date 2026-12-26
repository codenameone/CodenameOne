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

import com.codename1.impl.office.OdfText;
import com.codename1.impl.office.Rgb;
import com.codename1.impl.office.XmlText;
import com.codename1.impl.office.ZipParts;
import com.codename1.util.StringUtil;
import com.codename1.impl.xml.XmlScanner;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Reads OpenDocument text (`.odt`), the format of LibreOffice Writer.
///
/// Reads paragraph and text styles (named and automatic), headings, nested lists with their
/// start values, tables with spans, framed images, notes, annotations, tracked insertions and
/// deletions, and the common fields. Sections and frames of text are read as their content.
final class OdtReader {
    private static final int MAX_COLUMNS = 1024;

    private static final int MAX_ROWS = 32767;

    private final Map<String, byte[]> parts;
    private final long[] budget = {XmlScanner.MAX_DOCUMENT};
    // data styles by name, as markup an OpenDocument writer can put back
    private final Map<String, String> dataStyles = new HashMap<String, String>();
    // the style:ruby-properties of each ruby-family style, as read, by style name
    private final Map<String, String> rubyStyles = new HashMap<String, String>();
    // the frames kept for the writer, made on the first frame
    private OdfFrames frames;
    // the document's office:forms, kept while it can be written back as read
    private OdfFrames.Kept forms;
    private String userFieldDecls;
    // names of bookmarks the source wrote as a point (text:bookmark), not a start/end pair
    // comment id -> {the text read, the body kept as markup}
    private final Map<String, Object[]> commentBodies = new HashMap<String, Object[]>();
    private final java.util.Set<String> pointBookmarks = new java.util.HashSet<String>();
    // names of the source's reference marks (read as bookmarks)
    private final java.util.Set<String> referenceMarks = new java.util.HashSet<String>();
    // names a text:reference-ref points at, whether or not the mark is in the file
    private final java.util.Set<String> referenceTargets = new java.util.HashSet<String>();
    private final Ids ids = new Ids();
    /// Cells in all tables of the file together, repeats expanded. A repeat count turns a few
    /// bytes into a row or column of copies, so the totals are what bound memory.
    private static final int MAX_CELLS = 200000;
    private int cells;
    private final Map<String, Style> styles = new java.util.LinkedHashMap<String, Style>();
    // the row properties of the table being read, one entry per row (see Table.withOdtRowMarkup)
    private List<String> tableRowRaw;
    private final Map<String, String[]> listStyles = new HashMap<String, String[]>();
    // list styles with a picture bullet, as markup, and the kept form made of each when used
    private final Map<String, String> pictureLists = new HashMap<String, String>();
    // automatic list styles (L1, L2, ...) as markup in file order, and the names paragraphs used
    private final Map<String, String> automaticLists = new java.util.LinkedHashMap<String, String>();
    private final java.util.Set<String> usedLists = new java.util.HashSet<String>();
    // kept sections open around the content being read
    private int sectionDepth;
    // sections met inside a kept section, so the kept one can tell whether it holds any
    private int nestedSections;

    // whether the content being read is inside a section of the body that is kept as read
    private boolean inKeptSection;

    /// Marks a kept section nested inside another kept one: followed by its start tag it
    /// opens without closing the outer section; alone it closes only the nested section.
    static final String NESTED = "<!--cn1:nested-->";
    private final Map<String, Picture[]> listPictures = new HashMap<String, Picture[]>();
    private final Map<String, OdfFrames.KeptList> keptLists = new HashMap<String, OdfFrames.KeptList>();
    private final Map<String, String[]> listStyleFormats = new HashMap<String, String[]>();
    private final Map<String, Revision> changes = new HashMap<String, Revision>();
    private final Map<String, RichText> deletions = new HashMap<String, RichText>();
    // ids of deletions with an object whose markup is kept whole and read back as shown text
    private final java.util.Set<String> flattenedDeletions = new java.util.HashSet<String>();
    // deleted text -> the deletion's paragraphs and lists kept as markup, for a deletion with a list
    private final Map<String, OdfFrames.Kept> deletionMarkup = new HashMap<String, OdfFrames.Kept>();
    /// Whether the paragraph being read is the text of a tracked deletion.
    private boolean readingDeletion;
    private final Map<String, Comment> openComments = new HashMap<String, Comment>();
    private final List<Comment> comments = new ArrayList<Comment>();
    // the open tracked insertion's paragraph, its text length at text:change-start and the
    // annotations read inside it: a region that ends with no text added is the insertion of
    // those comments themselves (tdf115815), which no run can carry
    private String regionPara;
    private int regionLength;
    private List<String> regionComments;
    private String masterLayout;
    private final Map<String, String> masterPages = new HashMap<String, String>();
    private final Map<String, PageSpec> layouts = new HashMap<String, PageSpec>();
    private boolean trackChanges;
    /// Header and footer blocks: default header, first header, default footer, first footer.
    @SuppressWarnings("unchecked")
    private final List<Block>[] furniture = new List[6];
    /// The headers and footers of each master page by name.
    private final Map<String, HeaderFooters> masterSets = new HashMap<String, HeaderFooters>();
    private String firstMaster;
    private String watermark;
    private boolean sawWatermark;
    private boolean inBody;

    // notes being read around the current paragraph
    private int noteDepth;

    /// Whether the styles being read are content.xml's automatic ones.
    private boolean contentStyles;
    private boolean bodyStarted;
    private PageSpec firstPage;
    private int lineNumbers;
    private PageSpec currentPage;
    private int noteCounter;
    private int commentCounter;

    private OdtReader(Map<String, byte[]> parts) {
        this.parts = parts;
    }

    static Document read(InputStream in) throws IOException {
        return new OdtReader(ZipParts.read(in, "OpenDocument text")).read();
    }

    /// A style of either family; every field optional so a chain can be overlaid.
    static final class Style {
        String name;
        String display;
        String family;
        String parent;
        String listStyle;
        Integer outline;
        String master;
        String wrap;
        String horizontal;
        float distance = -1;
        PictureFormat pictureFormat;
        int shapeFill = -2;
        int shapeLine = -2;
        float shapeLineWidth = 0.75f;
        String shapeAnchor;
        int shapeVertical;
        boolean shapeShadow;
        int shapeTextColor = -2;
        float shapeTextSize = 12;
        boolean shapeBold;
        String clip;
        /// A paragraph style's own area fill element, as written; see `Paragraph.odfFill`.
        String paraFill;
        /// A paragraph style's own `text-properties` element, as written; see
        /// `Paragraph.odfMarkText`.
        String paraText;
        /// Whether a paragraph style has an empty `style:background-image`: no picture, stated.
        boolean paraNoImage;
        int columns;
        float columnGap = 36;
        float columnWidth;
        float rowHeight;
        // a table style's children and a column style's properties, as markup kept for a writer
        String tableRaw;
        String columnRaw;
        // a row style's properties element, as markup kept for a writer
        String rowRaw;
        // a cell style's style:data-style-name
        String dataStyle;
        Table.CellFormat cell;
        final DocxReader.Props run = new DocxReader.Props();
        final DocxReader.Para para = new DocxReader.Para();
    }

    private XmlScanner scanner(String part) throws IOException {
        byte[] b = parts.get(part);
        return b == null ? null : new XmlScanner(new ByteArrayInputStream(b), budget);
    }

    private Document read() throws IOException {
        byte[] mime = parts.get("mimetype");
        if (mime != null) {
            String m = StringUtil.newString(mime).trim();
            if (!m.startsWith("application/vnd.oasis.opendocument.text")) {
                throw new IOException("Not an OpenDocument text file: " + m);
            }
            master = m.startsWith("application/vnd.oasis.opendocument.text-master");
        }
        if (!parts.containsKey("content.xml")) {
            throw new IOException("Not an OpenDocument text file: it has no content.xml");
        }
        XmlScanner s = scanner("styles.xml");
        if (s != null) {
            readStyles(s);
        }
        String title = readTitle();
        readSettings();
        XmlScanner x = scanner("content.xml");
        List<Block> blocks = new ArrayList<Block>();
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if ("automatic-styles".equals(n)) {
                contentStyles = true;
                readStyleChildren(x);
                contentStyles = false;
            } else if ("tracked-changes".equals(n)) {
                trackChanges = !"false".equals(x.attr("track-changes"));
                readChanges(x);
            } else if ("text".equals(n)) {
                inBody = true;
                content(x, blocks, null);
                inBody = false;
            } else if ("font-face-decls".equals(n) || "scripts".equals(n)) {
                x.skipElement();
            }
        }
        PageSpec page = firstPage;
        String layout = masterLayout;
        if (page == null && layout != null) {
            page = layouts.get(layout);
        }
        if (page != null && lineNumbers > 0) {
            page = page.withLineNumbers(lineNumbers);
        }
        if (odtFootnotes != null || odtEndnotes != null) {
            page = page.withNoteNumbering(odtFootnotes, odtEndnotes);
        }
        Document d = new Document(blocks, page, title, ids.peek(), comments, trackChanges);
        d.odtMaster = master;
        Style standard = styles.get("Standard");
        d.language = styleLanguage(styles.get("!default-paragraph"));
        Map<String, String> langs = new HashMap<String, String>();
        for (Style st : styles.values()) {
            String l = "paragraph".equals(st.family) ? styleLanguage(st) : null;
            if (l != null && !l.equals(d.language)) {
                langs.put(st.name, l);
                if (st.display != null) {
                    langs.put(st.display, l);
                }
            }
        }
        d.styleLanguages = langs.isEmpty() ? null : langs;
        d.odtStandardFill = standard == null ? null : standard.paraFill;
        List<StyleDef> defs = new ArrayList<StyleDef>();
        for (Style st : styles.values()) {
            boolean character = st.display != null && "text".equals(st.family);
            StyleDef def = st.display != null && ("Standard".equals(st.parent) || character)
                    ? DocxReader.styleDef(st.display, st.run) : null;
            if (def == null && character && !StyleDef.isBuiltIn(st.display)) {
                def = new StyleDef(st.display, null, 0, StyleDef.NO_COLOR, false, false, false);
            }
            if (def != null) {
                def = def.withCharacter(character);
                defs.add(def);
            }
        }
        if (!defs.isEmpty()) {
            d = d.withStyles(defs);
        }
        if (!sources.isEmpty()) {
            d = d.withSources(sources);
        }
        HeaderFooters docSet = firstMaster != null && masterSets.containsKey(firstMaster)
                ? masterSets.get(firstMaster)
                : new HeaderFooters(furniture[0], furniture[3], furniture[1], furniture[4],
                        furniture[2], furniture[5]);
        d = d.withHeaderFooters(docSet);
        // ODF has no "same as previous": a master page whose set equals the one in force is
        // read back as linked, so an unlinked copy that is identical comes back linked
        HeaderFooters current = docSet;
        List<Block> nb = new ArrayList<Block>(d.blocks);
        for (int i = 0; i < nb.size(); i++) {
            Block b = nb.get(i);
            if (b instanceof SectionBreak) {
                SectionBreak br = (SectionBreak) b;
                if (br.headers != null && br.headers.sameContent(current)) {
                    nb.set(i, br.withHeaders(null));
                } else if (br.headers != null) {
                    current = br.headers;
                }
            }
        }
        d = d.withBlocks(nb);
        if (watermark != null && watermark.length() > 0) {
            d = d.withWatermark(watermark);
        }
        if (odtTheme != null) {
            d = d.withThemeKept(odtTheme);
        }
        d = d.withNextId(Math.max(d.nextId, ids.peek()));
        if (firstMaster != null && !"Standard".equals(firstMaster) && firstMaster.indexOf('"') < 0
                && firstMaster.indexOf('&') < 0 && firstMaster.indexOf('<') < 0) {
            d.odtFirstMaster = firstMaster;
        }
        d.odtForms = forms;
        d.odtUserFieldDecls = userFieldDecls;
        d.odtUnusedListStyles = unusedLists();
        if (!deletionMarkup.isEmpty()) {
            d.odtDeletionMarkup = deletionMarkup;
        }
        if (!commentBodies.isEmpty()) {
            d.odtCommentBodies = commentBodies;
        }
        if (!pointBookmarks.isEmpty()) {
            d.odtPointBookmarks = pointBookmarks;
        }
        if (!referenceMarks.isEmpty()) {
            d.odtReferenceMarks = referenceMarks;
        }
        if (!referenceTargets.isEmpty()) {
            d.odtReferenceTargets = referenceTargets;
        }
        d.odtFirstFurniturePrefix = firstFurniturePrefix;
        return d;
    }

    private PageSpec masterPage(String master) {
        String layout = master == null ? null : masterPages.get(master);
        return layout == null ? null : layouts.get(layout);
    }

    private PageSpec pageNow() {
        if (currentPage != null) {
            return currentPage;
        }
        PageSpec p = masterLayout == null ? null : layouts.get(masterLayout);
        return p == null ? PageSpec.A4 : p;
    }

    private String readTitle() throws IOException {
        XmlScanner x = scanner("meta.xml");
        if (x == null) {
            return null;
        }
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && "title".equals(x.name)) {
                return x.elementText().trim();
            }
        }
        return null;
    }

    private void readSettings() throws IOException {
        XmlScanner x = scanner("settings.xml");
        if (x == null) {
            return;
        }
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && "config-item".equals(x.name)
                    && "RecordChanges".equals(x.attr("name"))) {
                trackChanges = "true".equals(x.elementText().trim());
            }
        }
    }

    // ------------------------------------------------------------------ styles

    private void readStyles(XmlScanner x) throws IOException {
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if ("styles".equals(n) || "automatic-styles".equals(n)) {
                readStyleChildren(x);
            } else if ("master-styles".equals(n)) {
                for (int f = x.next(); f != XmlScanner.END && f != XmlScanner.EOF; f = x.next()) {
                    if (f == XmlScanner.START) {
                        if ("master-page".equals(x.name)) {
                            String layout = x.attr("page-layout-name");
                            // the first master page, unless one is named Standard; a master with
                            // no page layout of its own is still the first
                            boolean standard = masterPages.isEmpty()
                                    || "Standard".equals(x.attr("name"));
                            masterPages.put(x.attr("name"), layout);
                            if (standard) {
                                masterLayout = layout;
                            }
                            masterFurniture(x, standard, x.attr("name"));
                        } else {
                            x.skipElement();
                        }
                    }
                }
            }
        }
    }

    // "loext" when the source wrote its first-page furniture in LibreOffice's namespace
    private String firstFurniturePrefix;

    /// Reads a master page's header and footer; the model keeps the standard page's.
    private void masterFurniture(XmlScanner x, boolean keep, String name) throws IOException {
        @SuppressWarnings("unchecked")
        List<Block>[] slots = new List[6];
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            int slot = "header".equals(n) ? 0 : "header-first".equals(n) ? 1
                    : "header-left".equals(n) ? 2 : "footer".equals(n) ? 3
                    : "footer-first".equals(n) ? 4 : "footer-left".equals(n) ? 5 : -1;
            if ((slot == 1 || slot == 4) && x.qname != null && x.qname.startsWith("loext:")) {
                firstFurniturePrefix = "loext";
            }
            if (slot < 0 || "false".equals(x.attr("display"))) {
                x.skipElement();
                continue;
            }
            List<Block> b = new ArrayList<Block>();
            sawWatermark = false;
            content(x, b, null);
            if (sawWatermark) {
                // the watermark's own paragraph is not header text
                for (int i = 0; i < b.size(); i++) {
                    if (b.get(i) instanceof Paragraph
                            && ((Paragraph) b.get(i)).plainText().length() == 0) {
                        b.remove(i);
                        break;
                    }
                }
            }
            slots[slot] = b;
            if (keep) {
                furniture[slot] = b;
            }
        }
        if (name != null) {
            masterSets.put(name, new HeaderFooters(slots[0], slots[3], slots[1], slots[4],
                    slots[2], slots[5]));
        }
    }

    /// The text inside an element, skipping everything else.
    private static String shapeText(XmlScanner x) throws IOException {
        StringBuilder b = new StringBuilder();
        int depth = 1;
        while (depth > 0) {
            int e = x.next();
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e == XmlScanner.START) {
                depth++;
            } else if (e == XmlScanner.END) {
                depth--;
            } else if (e == XmlScanner.TEXT) {
                b.append(x.text);
            }
        }
        return b.toString().trim();
    }

    /// The document theme the styles carry, or null.
    private DocTheme odtTheme;

    private void readStyleChildren(XmlScanner x) throws IOException {
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if (x.qname != null && x.qname.startsWith("number:") && n.endsWith("-style")) {
                // a data style (date, time, number ...), kept as markup for the field naming it
                String name = x.attr("name");
                String raw = keptRaw(x.rawElement());
                if (name != null && raw != null) {
                    // LibreOffice writes a date style and a time style under one name (an
                    // odfdom fields round trip has both as N1); the second must not replace
                    // the first, so both stay together under the name they share
                    String had = dataStyles.get(name);
                    dataStyles.put(name, had == null ? raw : had.indexOf(raw) >= 0 ? had : had + raw);
                }
                continue;
            }
            if ("style".equals(n) || "default-style".equals(n)) {
                Style s = new Style();
                s.name = "default-style".equals(n) ? "!default-" + x.attr("family")
                        : x.attr("name");
                s.display = x.attr("display-name");
                s.family = x.attr("family");
                if ("Cn1Theme".equals(s.name) && x.attr("theme") != null) {
                    odtTheme = DocTheme.decode(x.attr("theme"));
                }
                s.parent = x.attr("parent-style-name");
                if (s.parent == null && !"default-style".equals(n)) {
                    s.parent = "!default-" + x.attr("family");
                }
                s.listStyle = x.attr("list-style-name");
                // resolved when a cell uses the style: a file may define its data styles after it
                s.dataStyle = "table-cell".equals(s.family) ? x.attr("data-style-name") : null;
                String outline = x.attr("default-outline-level");
                if (outline != null) {
                    try {
                        s.outline = Integer.valueOf(Integer.parseInt(outline.trim()));
                    } catch (NumberFormatException ignored) {
                        // not a level
                    }
                }
                String master = x.attr("master-page-name");
                if (master != null && master.length() > 0) {
                    s.master = master;
                }
                for (int f = x.next(); f != XmlScanner.END; f = x.next()) {
                    if (f == XmlScanner.EOF) {
                        throw new IOException("The OpenDocument file is truncated");
                    }
                    if (f != XmlScanner.START) {
                        continue;
                    }
                    String c = x.name;
                    if ("ruby-properties".equals(c) && "ruby".equals(s.family) && s.name != null) {
                        // the ruby's alignment and position, which the model has no field for
                        rubyStyles.put(s.name, x.rawElement());
                        // rawElement read it to its end
                        continue;
                    } else if ("text-properties".equals(c)) {
                        s.shapeTextColor = DrawingShape.parseHex(x.attr("color"), -2);
                        s.shapeTextSize = length(x.attr("font-size"), 12);
                        s.shapeBold = "bold".equals(x.attr("font-weight"));
                        textProps(x, s.run);
                        if ("paragraph".equals(s.family)) {
                            // kept for an empty paragraph, whose runs cannot carry it
                            s.paraText = keptRaw(x.rawElement());
                            continue;
                        }
                    } else if ("paragraph-properties".equals(c)) {
                        paraProps(x, s.para);
                        s.para.tabs = tabStops(x, s.para, s);
                        continue;
                    } else if ("graphic-properties".equals(c) && "paragraph".equals(s.family)) {
                        // a paragraph's area: kept as written, "no fill" and fill names included
                        s.paraFill = keptRaw(x.rawElement());
                        continue;
                    } else if ("graphic-properties".equals(c)) {
                        String wrap = x.attr("wrap");
                        String run = x.attr("run-through");
                        s.wrap = "parallel".equals(wrap) || "dynamic".equals(wrap)
                                || "left".equals(wrap) || "right".equals(wrap)
                                || "biggest".equals(wrap) ? Picture.SQUARE
                                : "none".equals(wrap) ? Picture.TOP_BOTTOM
                                : "background".equals(run) ? Picture.BEHIND : Picture.IN_FRONT;
                        String h = x.attr("horizontal-pos");
                        s.horizontal = "right".equals(h) || "outside".equals(h) ? Picture.RIGHT
                                : "center".equals(h) ? Picture.CENTER : Picture.LEFT;
                        s.distance = Math.max(length(x.attr("margin-left"), 0),
                                length(x.attr("margin-right"), 0));
                        s.pictureFormat = PictureFormatXml.odtRead(x);
                        s.clip = x.attr("clip");
                        String fill = x.attr("fill");
                        s.shapeFill = "none".equals(fill) ? -1 : "solid".equals(fill)
                                ? DrawingShape.parseHex(x.attr("fill-color"), -2) : -2;
                        String stroke = x.attr("stroke");
                        s.shapeLine = "none".equals(stroke) ? -1
                                : DrawingShape.parseHex(x.attr("stroke-color"), -2);
                        s.shapeLineWidth = length(x.attr("stroke-width"), 0.75f);
                        s.shapeAnchor = x.attr("textarea-vertical-align");
                        String swm = x.attr("writing-mode");
                        s.shapeVertical = "bt-lr".equals(swm) ? 2 : "tb-rl".equals(swm) || "tb".equals(swm) ? 1 : 0;
                        s.shapeShadow = "visible".equals(x.attr("shadow"));
                    } else if ("section-properties".equals(c)) {
                        s.columns = columnsOf(x, s);
                        continue;
                    } else if ("table-column-properties".equals(c)) {
                        s.columnWidth = length(x.attr("column-width"), 0);
                        s.columnRaw = keptRaw(x.rawElement());
                        continue;
                    } else if ("table".equals(s.family)) {
                        String raw = keptRaw(x.rawElement());
                        if (raw != null) {
                            s.tableRaw = s.tableRaw == null ? raw : s.tableRaw + raw;
                        }
                        continue;
                    } else if ("table-row-properties".equals(c)) {
                        String h = x.attr("min-row-height");
                        s.rowHeight = length(h != null ? h : x.attr("row-height"), 0);
                        s.rowRaw = keptRaw(x.rawElement());
                        continue;
                    } else if ("table-cell-properties".equals(c)) {
                        s.cell = cellProperties(x);
                        String kids = childrenOf(keptRaw(x.rawElement(), true));
                        if (kids.length() > 0) {
                            s.cell = s.cell.withOdfChildren(kids);
                        }
                        continue;
                    }
                    x.skipElement();
                }
                if (s.name != null) {
                    styles.put(s.name, s);
                }
            } else if ("list-style".equals(n)) {
                String name = x.attr("name");
                String[] kinds = new String[10];
                String[] formats = new String[10];
                // read as markup first: a list with picture bullets goes back verbatim
                String raw = x.rawElement();
                XmlScanner lx = new XmlScanner(new ByteArrayInputStream(StringUtil.getBytes(raw)), budget);
                lx.next();
                for (int f = lx.next(); f != XmlScanner.END; f = lx.next()) {
                    if (f == XmlScanner.EOF) {
                        throw new IOException("The OpenDocument file is truncated");
                    }
                    if (f != XmlScanner.START) {
                        continue;
                    }
                    int level = lx.intAttr("level", 0);
                    if (level >= 1 && level <= 10) {
                        if ("list-level-style-image".equals(lx.name)) {
                            Picture pic = bulletPicture(lx);
                            if (pic != null) {
                                Picture[] pics = listPictures.get(name);
                                if (pics == null) {
                                    pics = new Picture[10];
                                    if (name != null) {
                                        listPictures.put(name, pics);
                                    }
                                }
                                pics[level - 1] = pic;
                            }
                            continue;
                        }
                        if ("list-level-style-bullet".equals(lx.name)) {
                            kinds[level - 1] = Paragraph.BULLET;
                            formats[level - 1] = bulletFormat(lx.attr("bullet-char"), level - 1);
                        } else if ("list-level-style-number".equals(lx.name)) {
                            String fmt = lx.attr("num-format");
                            // an empty format is a level without a label, still a list level
                            kinds[level - 1] = Paragraph.NUMBERED;
                            formats[level - 1] = fmt != null && fmt.length() == 0
                                    ? Paragraph.FORMAT_NONE
                                    : numberFormat(fmt, lx.intAttr("display-levels", 1), level - 1);
                        }
                    }
                    lx.skipElement();
                }
                // a picture-bullet list of content.xml under any name (Word's LFO15) is
                // automatic too, carried even when no paragraph uses it
                if (name != null && (automaticListName(name)
                        || contentStyles && raw.indexOf("list-level-style-image") >= 0)) {
                    automaticLists.put(name, raw);
                }
                if (name != null && raw.indexOf("list-level-style-image") >= 0) {
                    pictureLists.put(name, raw);
                }
                if (name != null) {
                    listStyles.put(name, kinds);
                    boolean multi = false;
                    for (String f : formats) {
                        multi |= Paragraph.FORMAT_MULTILEVEL.equals(f);
                    }
                    for (int k = 0; multi && k < formats.length; k++) {
                        if (Paragraph.NUMBERED.equals(kinds[k])
                                && !Paragraph.FORMAT_NONE.equals(formats[k])) {
                            formats[k] = Paragraph.FORMAT_MULTILEVEL;
                        }
                    }
                    listStyleFormats.put(name, formats);
                }
            } else if ("notes-configuration".equals(n)) {
                boolean end = "endnote".equals(x.attr("note-class"));
                NoteNumbering rules = notesConfiguration(x, end);
                if (end) {
                    odtEndnotes = rules;
                } else {
                    odtFootnotes = rules;
                }
                x.skipElement();
            } else if ("page-layout".equals(n)) {
                String name = x.attr("name");
                for (int f = x.next(); f != XmlScanner.END; f = x.next()) {
                    if (f == XmlScanner.EOF) {
                        throw new IOException("The OpenDocument file is truncated");
                    }
                    if (f != XmlScanner.START) {
                        continue;
                    }
                    if ("page-layout-properties".equals(x.name) && name != null) {
                        float w = length(x.attr("page-width"), 595.28f);
                        float h = length(x.attr("page-height"), 841.89f);
                        PageSpec spec = null;
                        try {
                            spec = new PageSpec(w, h,
                                    length(x.attr("margin-top"), 72),
                                    length(x.attr("margin-right"), 72),
                                    length(x.attr("margin-bottom"), 72),
                                    length(x.attr("margin-left"), 72));
                        } catch (IllegalArgumentException ignored) {
                            // a layout with no room: keep the default
                        }
                        if (spec != null) {
                            spec = pageExtras(x, spec);
                        }
                        Style cols = new Style();
                        int count = columnsOf(x, cols);
                        if (spec != null) {
                            layouts.put(name, spec.withColumns(count, cols.columnGap));
                        }
                        continue;
                    }
                    boolean head = "header-style".equals(x.name);
                    if ((head || "footer-style".equals(x.name)) && layouts.get(name) != null) {
                        layouts.put(name, distance(x, layouts.get(name), head));
                        continue;
                    }
                    x.skipElement();
                }
            } else if ("linenumbering-configuration".equals(n)) {
                if ("true".equals(x.attr("number-lines"))) {
                    lineNumbers = Math.max(1, x.intAttr("increment", 1));
                }
                x.skipElement();
            } else {
                x.skipElement();
            }
        }
    }

    /// A page layout's header or footer distance, from the gap a header-style leaves.
    private static PageSpec distance(XmlScanner x, PageSpec spec, boolean head) throws IOException {
        PageSpec out = spec;
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e == XmlScanner.START) {
                if ("header-footer-properties".equals(x.name)) {
                    float gap = length(x.attr(head ? "margin-bottom" : "margin-top"), -1);
                    if (gap >= 0) {
                        out = head ? out.withHeaderDistance(Math.max(0, out.top - gap), out.footerDistance)
                                : out.withHeaderDistance(out.headerDistance, Math.max(0, out.bottom - gap));
                    }
                }
                x.skipElement();
            }
        }
        return out;
    }

    /// The tab stops among a paragraph-properties element's children, read to its end.
    private static List<TabStop> tabStops(XmlScanner x, DocxReader.Para para, Style style)
            throws IOException {
        List<TabStop> out = null;
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("drop-cap".equals(x.name)) {
                try {
                    int lines = Integer.parseInt(x.attr("lines"));
                    if (lines > 1) {
                        para.dropCap = Integer.valueOf(lines);
                        String dist = x.attr("distance");
                        para.dropCapMargin = Boolean.valueOf(dist != null && dist.startsWith("-"));
                    }
                } catch (NumberFormatException ignored) {
                    // no drop cap
                }
            }
            if ("background-image".equals(x.name) && x.attr("href") == null && style != null) {
                style.paraNoImage = true;
            }
            if (!"tab-stops".equals(x.name)) {
                x.skipElement();
                continue;
            }
            out = new ArrayList<TabStop>();
            for (int f = x.next(); f != XmlScanner.END; f = x.next()) {
                if (f == XmlScanner.EOF) {
                    throw new IOException("The OpenDocument file is truncated");
                }
                if (f == XmlScanner.START) {
                    tabStop(x, out);
                }
            }
        }
        return out;
    }

    private static void tabStop(XmlScanner x, List<TabStop> out) throws IOException {
        if ("tab-stop".equals(x.name) && out.size() < 64) {
            String type = x.attr("type");
            String a = "char".equals(type) ? TabStop.DECIMAL : "right".equals(type)
                    ? TabStop.RIGHT : "center".equals(type) ? TabStop.CENTER : TabStop.LEFT;
            String text = x.attr("leader-text");
            String ls = x.attr("leader-style");
            char leader = text != null && text.length() == 1 ? text.charAt(0)
                    : "dotted".equals(ls) ? '.' : "solid".equals(ls) ? '_' : 0;
            out.add(new TabStop(length(x.attr("position"), 0), a, leader));
        }
        x.skipElement();
    }

    /// The column count among an element's children, read to its end; the gap goes into
    /// `into`.
    private static int columnsOf(XmlScanner x, Style into) throws IOException {
        int count = 1;
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e == XmlScanner.START) {
                if ("columns".equals(x.name)) {
                    count = x.intAttr("column-count", 1);
                    into.columnGap = length(x.attr("column-gap"), 36);
                }
                x.skipElement();
            }
        }
        return count;
    }

    /// A length in points from an ODF measure such as `2cm`, `12pt` or `0.5in`.
    static float length(String v, float fallback) {
        return OdfText.length(v, fallback);
    }

    private static void textProps(XmlScanner x, DocxReader.Props p) {
        String enclose = x.attr("char-enclose");
        if (enclose != null) {
            p.enclose = Integer.valueOf("circle".equals(enclose) ? TextStyle.ENCLOSE_CIRCLE
                    : "square".equals(enclose) ? TextStyle.ENCLOSE_SQUARE : TextStyle.ENCLOSE_NONE);
        }
        String language = x.attr("language");
        if (language != null) {
            p.language = languageTag(language, x.attr("country"));
        }
        OdfText.TextProps t = OdfText.TextProps.read(x);
        if (t.font != null) {
            p.font = t.font;
        }
        if (t.bold != null) {
            p.bold = t.bold;
        }
        if (t.italic != null) {
            p.italic = t.italic;
        }
        if (t.underline != null) {
            p.underline = t.underline;
        }
        if (t.strike != null) {
            p.strike = t.strike;
        }
        if (t.color != null) {
            p.color = t.color;
        }
        if (t.background != null) {
            p.background = t.background;
        }
        String themeColor = x.attr("cn1-theme-color");
        if (themeColor != null && p.color != null) {
            p.themeColor = themeColor;
        }
        String themeFill = x.attr("cn1-theme-fill");
        if (themeFill != null && p.background != null) {
            p.themeFill = themeFill;
        }
        if (t.size != null) {
            p.size = t.size;
        }
        if (t.script != null) {
            p.script = t.script;
        }
        if (t.hidden != null) {
            p.hidden = t.hidden;
        }
        p.effectsOn = (p.effectsOn & ~t.effectsOff) | t.effectsOn;
        p.effectsOff = (p.effectsOff & ~t.effectsOn) | t.effectsOff;
        if (t.spacing != null) {
            p.spacing = t.spacing;
        }
        if (t.positionPercent != null) {
            p.positionPercent = t.positionPercent;
        }
        if (t.scale != null) {
            p.scale = t.scale;
        }
    }

    /// The BCP 47 tag of an OpenDocument `fo:language` and `fo:country` pair: "en" and "US"
    /// make `en-US`. `zxx` (no language) stays `zxx`; "none" as a country adds nothing.
    static String languageTag(String language, String country) {
        if (country == null || country.length() == 0 || "none".equals(country)
                || "zxx".equals(language)) {
            return language;
        }
        return language + "-" + country;
    }

    private static String bulletFormat(String c, int level) {
        String[] defaults = {"\u2022", "\u25e6", "\u25aa"};
        if (c == null || c.length() != 1 || c.equals(defaults[level % 3])) {
            return "";
        }
        return c.charAt(0) >= 0xf000 && c.charAt(0) <= 0xf0ff ? "" : c;
    }

    private static String numberFormat(String fmt, int displayLevels, int level) {
        if (displayLevels > 1) {
            return Paragraph.FORMAT_MULTILEVEL;
        }
        String[] defaults = {"1", "a", "i"};
        if (fmt == null || fmt.equals(defaults[level % 3])) {
            return "";
        }
        return "1".equals(fmt) ? Paragraph.FORMAT_DECIMAL : "a".equals(fmt) ? Paragraph.FORMAT_LOWER_LETTER
                : "A".equals(fmt) ? Paragraph.FORMAT_UPPER_LETTER : "i".equals(fmt) ? Paragraph.FORMAT_LOWER_ROMAN
                : "I".equals(fmt) ? Paragraph.FORMAT_UPPER_ROMAN : "";
    }

    // "0.5pt solid #ff0000" as {width in eighths of a point, colour}, or null for none.
    private static int[] border(String v) {
        if (v == null || v.length() == 0 || "none".equals(v)) {
            return null;
        }
        int[] out = {4, 0};
        int sp = v.indexOf(' ');
        out[0] = Math.max(2, Math.min(96, Math.round(length(sp < 0 ? v : v.substring(0, sp), 0.5f) * 8)));
        int hash = v.indexOf('#');
        if (hash >= 0 && v.length() >= hash + 7) {
            out[1] = Rgb.parse6(v.substring(hash + 1, hash + 7), 0);
        }
        return out;
    }

    private static void paraProps(XmlScanner x, DocxReader.Para p) {
        paraPropsBase(x, p);
        if ("justify".equals(x.attr("fo:text-align-last")) && "justify".equals(x.attr("fo:text-align"))) {
            p.align = Paragraph.DISTRIBUTE;
        }
        if (x.attr("fo:keep-together") != null) {
            p.keepLines = Boolean.valueOf("always".equals(x.attr("fo:keep-together")));
        }
        if (x.attr("fo:widows") != null) {
            p.widow = Boolean.valueOf(!"0".equals(x.attr("fo:widows")));
        }
        String mode = x.attr("style:writing-mode");
        if (mode != null && (mode.startsWith("rl") || mode.startsWith("lr"))) {
            // "page" and the vertical modes inherit
            p.rtl = Boolean.valueOf(mode.startsWith("rl"));
        }
        String bg = x.attr("fo:background-color");
        if (bg != null) {
            p.shading = Integer.valueOf(bg.startsWith("#") && bg.length() == 7 ? Rgb.parse6(bg.substring(1), -1)
                    : -1);
        }
        String[] sides = {"top", "bottom", "left", "right"};
        String all = x.attr("fo:border");
        for (int i = 0; i < 4; i++) {
            String v = x.attr("fo:border-" + sides[i]);
            int[] b = border(v != null ? v : all);
            if (b != null) {
                if (p.border == null) {
                    p.border = new int[] {0, 0, 4};
                }
                p.border[0] |= 1 << i;
                p.border[1] = b[1];
                p.border[2] = b[0];
            }
        }
    }

    private static void paraPropsBase(XmlScanner x, DocxReader.Para p) {
        String align = x.attr("fo:text-align");
        if (align != null) {
            p.align = "center".equals(align) ? Paragraph.CENTER : "end".equals(align)
                    || "right".equals(align) ? Paragraph.RIGHT : "justify".equals(align)
                    ? Paragraph.JUSTIFY : Paragraph.LEFT;
        }
        if (x.attr("fo:margin-top") != null) {
            p.before = Float.valueOf(length(x.attr("fo:margin-top"), 0));
        }
        if (x.attr("fo:margin-bottom") != null) {
            p.after = Float.valueOf(length(x.attr("fo:margin-bottom"), 0));
        }
        if (x.attr("fo:margin-left") != null) {
            p.indent = Float.valueOf(length(x.attr("fo:margin-left"), 0));
        }
        if (x.attr("fo:margin-right") != null) {
            p.rightIndent = Float.valueOf(length(x.attr("fo:margin-right"), 0));
        }
        if (x.attr("fo:text-indent") != null) {
            p.firstLine = Float.valueOf(length(x.attr("fo:text-indent"), 0));
        }
        String lh = x.attr("fo:line-height");
        if (lh != null && lh.endsWith("%")) {
            try {
                float v = Float.parseFloat(lh.substring(0, lh.length() - 1)) / 100;
                if (v > 0 && v < 10) {
                    p.spacing = Float.valueOf(Math.round(v * 100) / 100f);
                }
            } catch (NumberFormatException ignored) {
                // not a percentage
            }
        }
        if ("page".equals(x.attr("fo:break-before"))) {
            p.pageBreak = Boolean.TRUE;
        } else if ("column".equals(x.attr("fo:break-before"))) {
            p.columnBreak = Boolean.TRUE;
        }
        if ("always".equals(x.attr("fo:keep-with-next"))) {
            p.keepNext = Boolean.TRUE;
        }
    }

    private DocxReader.Props runOf(String name) {
        DocxReader.Props out = new DocxReader.Props();
        runOf(name, out, 0);
        return out;
    }

    private void runOf(String name, DocxReader.Props out, int depth) {
        Style s = name == null ? null : styles.get(name);
        if (s == null || depth > 20) {
            return;
        }
        runOf(s.parent, out, depth + 1);
        out.overlay(s.run);
        if (s.display != null && "text".equals(s.family) && !s.name.startsWith("!")) {
            out.charStyle = s.display;
        }
    }

    /// The area fill element of automatic paragraph style `name` itself, or null.
    private String ownFill(String name) {
        Style s = name == null || !isAutomatic(name) ? null : styles.get(name);
        return s == null ? null : s.paraFill;
    }

    /// The text properties element of automatic paragraph style `name` itself, or null.
    private String ownText(String name) {
        Style s = name == null || !isAutomatic(name) ? null : styles.get(name);
        return s == null ? null : s.paraText;
    }

    /// Whether automatic paragraph style `name` itself has an empty background picture.
    private boolean ownNoImage(String name) {
        Style s = name == null || !isAutomatic(name) ? null : styles.get(name);
        return s != null && s.paraNoImage;
    }

    private DocxReader.Para paraOf(String name) {
        DocxReader.Para out = new DocxReader.Para();
        paraOf(name, out, 0);
        return out;
    }

    private void paraOf(String name, DocxReader.Para out, int depth) {
        Style s = name == null ? null : styles.get(name);
        if (s == null && depth == 0) {
            // a paragraph with no style, or one the file never defines, takes the default
            // paragraph style, as a styled one does through its parent chain
            s = styles.get("!default-paragraph");
        }
        if (s == null || depth > 20) {
            return;
        }
        paraOf(s.parent, out, depth + 1);
        out.overlay(s.para);
    }

    /// The first named (non-automatic) style up a chain, for the paragraph's style name.
    private String namedStyle(String name, Integer[] outline) {
        String n = name;
        for (int depth = 0; n != null && depth < 20; depth++) {
            Style s = styles.get(n);
            if (s == null) {
                return n;
            }
            if (s.outline != null && outline[0] == null) {
                outline[0] = s.outline;
            }
            if (s.display != null || !isAutomatic(n)) {
                return s.display != null ? s.display : n;
            }
            n = s.parent;
        }
        return null;
    }

    /// Whether `name` is an automatic list style's (`L` and a number).
    private static boolean automaticListName(String name) {
        if (name.length() < 2 || name.charAt(0) != 'L') {
            return false;
        }
        for (int i = 1; i < name.length(); i++) {
            if (name.charAt(i) < '0' || name.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    /// The automatic list styles no paragraph used, renamed so they never meet a name the
    /// writer makes; null when there are none. One holding a picture bullet is kept too: the
    /// package carries every entry the final markup names, so its picture travels with it.
    private String unusedLists() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : automaticLists.entrySet()) {
            String raw = e.getValue();
            String mark = "style:name=\"" + e.getKey() + "\"";
            int at = raw.indexOf(mark);
            int gt = raw.indexOf('>');
            if (usedLists.contains(e.getKey()) || at < 0 || at > gt || OdtWriter.ownListStyle(raw)) {
                continue;
            }
            b.append(raw.substring(0, at)).append("style:name=\"").append(OdfFrames.RENAMED)
                    .append('u').append(e.getKey()).append('"')
                    .append(raw.substring(at + mark.length()));
        }
        return b.length() == 0 ? null : b.toString();
    }

    private static boolean isAutomatic(String name) {
        // automatic styles are named P1, T12, ... by every writer that matters
        if (name.length() < 2 || name.charAt(0) != 'P' && name.charAt(0) != 'T') {
            return false;
        }
        for (int i = 1; i < name.length(); i++) {
            if (name.charAt(i) < '0' || name.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    private String styleName(String odfName, int headingLevel) {
        if (headingLevel > 0) {
            // a text:h keeps a custom style it names: its level is the paragraph's outline
            // level, not a rename to HeadingN
            String own = odfName == null ? null : styleName(odfName, 0);
            if (own == null || !customHeading(own)) {
                return "Heading" + Math.min(6, headingLevel);
            }
            return own;
        }
        Integer[] outline = new Integer[1];
        String name = namedStyle(odfName, outline);
        if (name == null) {
            return "Normal";
        }
        String fold = Ids.asciiLower(name).replace("_20_", "").replace(" ", "");
        if (fold.startsWith("heading") && fold.length() == 8 && fold.charAt(7) >= '1'
                && fold.charAt(7) <= '6') {
            return "Heading" + fold.charAt(7);
        }
        if ("title".equals(fold)) {
            return "Title";
        }
        if ("quotations".equals(fold) || "quote".equals(fold)) {
            return "Quote";
        }
        if ("preformattedtext".equals(fold) || "code".equals(fold)) {
            return "Code";
        }
        if ("standard".equals(fold) || "textbody".equals(fold) || "default".equals(fold)
                || "normal".equals(fold) || "defaultparagraphstyle".equals(fold)) {
            return "Normal";
        }
        return name.replace("_20_", " ");
    }

    // ------------------------------------------------------------------ tracked changes

    private void readChanges(XmlScanner x) throws IOException {
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e != XmlScanner.START || !"changed-region".equals(x.name)) {
                if (e == XmlScanner.START) {
                    x.skipElement();
                }
                continue;
            }
            String id = x.attr("id");
            String kind = null;
            String author = null;
            String date = null;
            RichText.Builder deleted = new RichText.Builder();
            StringBuilder body = new StringBuilder();
            boolean hasList = false;
            int depth = 1;
            while (depth > 0) {
                int f = x.next();
                if (f == XmlScanner.EOF) {
                    throw new IOException("The OpenDocument file is truncated");
                }
                if (f == XmlScanner.END) {
                    depth--;
                    continue;
                }
                if (f != XmlScanner.START) {
                    continue;
                }
                String n = x.name;
                if ("insertion".equals(n) || "deletion".equals(n)
                        || "format-change".equals(n)) {
                    kind = n;
                    depth++;
                } else if ("creator".equals(n)) {
                    author = x.elementText().trim();
                } else if ("date".equals(n)) {
                    date = x.elementText().trim();
                } else if (("p".equals(n) || "h".equals(n) || "list".equals(n))
                        && "deletion".equals(kind)) {
                    // read from its markup, which a deletion with a list keeps whole
                    String raw = x.rawElement();
                    body.append(raw);
                    hasList |= "list".equals(n);
                    XmlScanner sx = new XmlScanner(new ByteArrayInputStream(StringUtil.getBytes(raw)),
                            budget);
                    sx.next();
                    if ("list".equals(n)) {
                        deletedList(sx, deleted);
                    } else {
                        deletedParagraph(sx, "h".equals(n), deleted);
                    }
                } else {
                    depth++;
                }
            }
            if (id == null || kind == null) {
                continue;
            }
            // a format-change region marks text that stays, formatted differently: its runs
            // carry a formatting change (ODF keeps no earlier properties to restore)
            Revision r = new Revision(id, "deletion".equals(kind) ? Revision.DELETE
                    : "format-change".equals(kind) ? Revision.PROPERTY_CHANGE : Revision.INSERT,
                    author, date);
            changes.put(id, r);
            if (r.isDeletion()) {
                RichText text = deleted.build();
                deletions.put(id, text);
                boolean objects = withObject(text);
                // a deletion whose text is blank held markup the model has no run for (a
                // placeholder): its region goes back as read
                boolean blank = body.length() > 0 && text.plainText().trim().length() == 0;
                // a bookmark inside deleted text has no place in the model's deleted runs (marks
                // are kept per paragraph): the region goes back as read, the marks inside it
                boolean marks = body.indexOf("<text:bookmark") >= 0;
                // a field, mark or note in deleted text is read as itself, carrying the
                // deletion; only a deletion whose markup the model cannot hold goes back as read
                if ((hasList || marks) && text.length() > 0 || blank) {
                    if (frames == null) {
                        frames = new OdfFrames(parts);
                    }
                    OdfFrames.Kept k = frames.keep(body.toString());
                    if (k != null) {
                        deletionMarkup.put(objects || blank ? deletedText(text) : text.plainText(), k);
                        if (objects && !blank) {
                            flattenedDeletions.add(id);
                        }
                    }
                }
            }
        }
    }

    /// Whether deleted text `t` holds an inline object (a field, a placeholder).
    private static boolean withObject(RichText t) {
        for (int i = 0; i < t.runCount(); i++) {
            if (t.runObject(i) != null) {
                return true;
            }
        }
        return false;
    }

    /// The shown text of every run of deleted text `t`, objects included; an object's
    /// replacement character reads as the space plain text holds in its place.
    private static String deletedText(RichText t) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < t.runCount(); i++) {
            String s = t.runText(i);
            for (int c = 0; c < s.length(); c++) {
                char ch = s.charAt(c);
                b.append(ch == '\uFFFC' ? ' ' : ch);
            }
        }
        return b.toString();
    }

    /// Appends the text of deleted paragraph `x` (positioned on its start) to `deleted`, a
    /// line break before it when text precedes. The break takes the style of the text before
    /// it, so a deletion in one style stays one run and a writer can recognise it whole.
    private void deletedParagraph(XmlScanner x, boolean heading, RichText.Builder deleted)
            throws IOException {
        List<Block> tmp = new ArrayList<Block>();
        boolean was = readingDeletion;
        readingDeletion = true;
        try {
            paragraph(x, tmp, heading, null);
        } finally {
            readingDeletion = was;
        }
        for (Block b : tmp) {
            if (b instanceof Paragraph) {
                if (deleted.length() > 0) {
                    RichText sofar = deleted.build();
                    deleted.append("\n", sofar.styleAt(sofar.length() - 1));
                }
                deleted.append(((Paragraph) b).text);
            }
        }
    }

    /// Appends the text of every paragraph of deleted list `x`, nested lists included.
    private void deletedList(XmlScanner x, RichText.Builder deleted) throws IOException {
        for (int e = x.next(); e != XmlScanner.END && e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            if ("p".equals(x.name) || "h".equals(x.name)) {
                deletedParagraph(x, "h".equals(x.name), deleted);
            } else if (!"list".equals(x.name) && !"list-item".equals(x.name)
                    && !"list-header".equals(x.name)) {
                x.skipElement();
            }
        }
    }

    // ------------------------------------------------------------------ blocks

    /// Reads block content to the end of the current element. `list` is the list context
    /// (style name, level, start) or null outside a list.
    private void content(XmlScanner x, List<Block> out, ListContext list) throws IOException {
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if ("p".equals(n) || "h".equals(n)) {
                paragraph(x, out, "h".equals(n), list);
                if (list != null) {
                    list.start = 0;
                }
            } else if ("list".equals(n)) {
                ListContext inner = new ListContext();
                String style = x.attr("style-name");
                inner.style = style != null ? style : list != null ? list.style : null;
                inner.level = list == null ? 0 : Math.min(8, list.level + 1);
                content(x, out, inner);
            } else if ("list-item".equals(n) || "list-header".equals(n)) {
                if (list != null) {
                    int start = x.intAttr("start-value", 0);
                    if (start > 0) {
                        list.start = start;
                    }
                }
                int first = out.size();
                content(x, out, list);
                if (list != null && "list-header".equals(n)) {
                    // the paragraphs of a header show no label
                    for (int i = first; i < out.size(); i++) {
                        Block b = out.get(i);
                        if (b instanceof Paragraph && !Paragraph.NO_LIST.equals(((Paragraph) b).list)) {
                            out.set(i, ((Paragraph) b).withListHeader(true));
                        }
                    }
                }
            } else if ("section-source".equals(n)) {
                // the file a linked section (a master document's sub-document) shows
                String href = x.attr("href");
                if (href != null && href.length() > 0) {
                    sectionSource = href;
                }
                x.skipElement();
            } else if ("table".equals(n)) {
                Table t = table(x);
                if (t != null) {
                    out.add(t);
                }
            } else if ("section".equals(n) && inBody && list == null) {
                Style st = styles.get(x.attr("style-name"));
                int cols = st == null ? 0 : st.columns;
                String secName = x.attr("name");
                boolean secProtected = "true".equals(x.attr("protected"));
                boolean secHidden = "none".equals(x.attr("display"));
                String secKey = x.attr("protection-key");
                String secAlgorithm = x.attr("protection-key-digest-algorithm");
                boolean named = secName != null || secProtected || secHidden || secKey != null;
                OdfFrames.Kept head = sectionDepth == 0 || inKeptSection ? keptSection(x) : null;
                if (sectionDepth > 0 && head == null) {
                    nestedSections++;
                }
                if (head != null && sectionDepth > 0) {
                    // a section inside a kept one: its start tag opens inside the outer
                    // section and its close ends only itself, so the nesting goes back as read
                    PageSpec around = pageNow();
                    SectionBreak nestedOpen = new SectionBreak(ids.next('p'), cols > 1
                            ? around.withColumns(cols, st.columnGap) : around, false);
                    out.add(nestedOpen.withSection(secName, secProtected, secHidden, secKey,
                            secAlgorithm).withOdfSection(new OdfFrames.Kept(NESTED + head.xml,
                            head.styles, head.parts, head.types)));
                    sectionDepth++;
                    // a nested section's link is not kept: the model's linked sections are flat
                    String outerSource = sectionSource;
                    content(x, out, null);
                    sectionSource = outerSource;
                    sectionDepth--;
                    out.add(new SectionBreak(ids.next('p'), around, false).withOdfSection(
                            new OdfFrames.Kept(NESTED, head.styles, head.parts, head.types)));
                } else if (head != null) {
                    // a section of the body goes back as it was read, its style too -- unless
                    // it holds sections of its own: the model's sections are flat, so then the
                    // nested ones are written from the model and the outer one is not kept
                    PageSpec around = pageNow();
                    SectionBreak open = new SectionBreak(ids.next('p'), cols > 1
                            ? around.withColumns(cols, st.columnGap) : around, false);
                    List<Block> inner = new ArrayList<Block>();
                    int nestedBefore = nestedSections;
                    sectionDepth++;
                    boolean wasKept = inKeptSection;
                    inKeptSection = true;
                    String outerSource = sectionSource;
                    sectionSource = null;
                    content(x, inner, null);
                    String linked = sectionSource;
                    sectionSource = outerSource;
                    inKeptSection = wasKept;
                    sectionDepth--;
                    SectionBreak close = new SectionBreak(ids.next('p'), around, false);
                    if (nestedSections == nestedBefore) {
                        out.add(open.withSection(secName, secProtected, secHidden, secKey,
                                secAlgorithm).withOdfSection(head).withSubDocument(linked));
                        out.addAll(inner);
                        out.add(close.withOdfSection(
                                new OdfFrames.Kept("", head.styles, head.parts, head.types)));
                    } else {
                        if (cols > 1) {
                            out.add(open);
                        }
                        out.addAll(inner);
                        if (cols > 1) {
                            out.add(close);
                        }
                    }
                } else if (cols > 1 || named) {
                    PageSpec around = pageNow();
                    int openAt = out.size();
                    out.add(new SectionBreak(ids.next('p'), cols > 1 ? around.withColumns(cols,
                            st.columnGap) : around, false).withSection(secName, secProtected,
                            secHidden, secKey, secAlgorithm));
                    String outerSource = sectionSource;
                    sectionSource = null;
                    content(x, out, null);
                    if (sectionSource != null) {
                        out.set(openAt, ((SectionBreak) out.get(openAt)).withSubDocument(sectionSource));
                    }
                    sectionSource = outerSource;
                    out.add(new SectionBreak(ids.next('p'), around, false));
                } else {
                    content(x, out, null);
                }
            } else if (isIndex(n) && inBody && list == null && sectionDepth == 0) {
                keptIndex(x, out);
            } else if ("index-title".equals(n) && titleTag == null && out.isEmpty()
                    && titlePending) {
                // the title an index opens with, read as blocks between its own tags
                titlePending = false;
                titleTag = startTag(x).toString();
                content(x, out, list);
                titleEnd = out.size();
            } else if ("section".equals(n) || "index-body".equals(n) || "deletion".equals(n)
                    || "index-title".equals(n)
                    || "table-of-content".equals(n) || "alphabetical-index".equals(n)) {
                if ("table-of-content".equals(n) || "alphabetical-index".equals(n)) {
                    // read only the generated body, not the template
                    for (int f = x.next(); f != XmlScanner.END && f != XmlScanner.EOF;
                            f = x.next()) {
                        if (f == XmlScanner.START) {
                            if ("index-body".equals(x.name)) {
                                content(x, out, list);
                            } else {
                                x.skipElement();
                            }
                        }
                    }
                } else {
                    content(x, out, list);
                }
            } else if ("tracked-changes".equals(n)) {
                // the log's own switch, where it sits in office:text, is the source's setting
                if (inBody && list == null) {
                    trackChanges = !"false".equals(x.attr("track-changes"));
                }
                readChanges(x);
            } else if ("forms".equals(n) && inBody && list == null && forms == null) {
                // the form model draw:control elements name by id: carried whole, with the
                // styles and parts it names, so the controls kept as markup still work
                if (frames == null) {
                    frames = new OdfFrames(parts);
                }
                forms = frames.keep(x.rawElement());
            } else if ("user-field-decls".equals(n) && inBody && list == null
                    && userFieldDecls == null) {
                // the values user fields show: plain text: elements, carried whole
                userFieldDecls = x.rawElement();
            } else if (("frame".equals(n) || "custom-shape".equals(n) || "control".equals(n))
                    && inBody && list == null) {
                // anchored to the page, outside any paragraph: kept only while it is verbatim
                frameEquation = null;
                Picture pic = keptFrame(x, n);
                frameEquation = null;
                if (pic != null && pic.odfKept != null) {
                    out.add(pic);
                }
            } else if (otherShape(n) && inBody && list == null) {
                // a page-anchored shape, group or 3D scene the model has no form for: kept
                // verbatim with its graphic styles while unedited
                if (frames == null) {
                    frames = new OdfFrames(parts);
                }
                String raw = x.rawElement();
                Picture pic = placeholder(raw, frames.keep(raw));
                if (pic != null) {
                    out.add(pic);
                }
            } else {
                x.skipElement();
            }
        }
    }

    static final class ListContext {
        String style;
        int level;
        int start;
    }

    // ------------------------------------------------------------------ paragraphs

    private final class Para {
        final String id;
        final RichText.Builder text = new RichText.Builder();
        String link = "";
        Revision revision;
        boolean space = true;
        // the text length after the last explicit `text:s` or `text:tab`: ODF makes those
        // characters content, so only the collapsible source white space after it is trimmed
        int explicitEnd;
        // the run of a whole field's open mark (see closeWholeField), or -1
        int wholeField = -1;
        String wholeInstruction;
        String wholeFormData;
        final List<String> bookmarks = new ArrayList<String>();
        // index marks opened in this paragraph and not yet closed: id, run, attributes
        List<Object> openMarks;

        Para(String id) {
            this.id = id;
        }

        void add(String s, DocxReader.Props props) {
            if (s.length() == 0) {
                return;
            }
            text.append(s, style(props, link, revision));
        }
    }

    private void paragraph(XmlScanner x, List<Block> out, boolean heading, ListContext list)
            throws IOException {
        String styleName = x.attr("style-name");
        boolean pictureBlock = "true".equals(x.attr("picture-block"));
        int level = heading ? Math.max(1, x.intAttr("outline-level", 1)) : 0;
        Style own = styleName == null ? null : styles.get(styleName);
        if (inBody && noteDepth == 0 && own != null && own.master != null
                && masterPage(own.master) != null) {
            PageSpec mp = masterPage(own.master);
            if (!bodyStarted) {
                firstPage = mp;
                firstMaster = own.master;
            } else {
                out.add(new SectionBreak(ids.next('p'), mp, true, masterSets.get(own.master)));
            }
            currentPage = mp;
        }
        if (inBody) {
            bodyStarted = true;
        }
        Para p = new Para(ids.next('p'));
        DocxReader.Props base = runOf(styleName);
        spans(x, p, base);
        DocxReader.Para props = paraOf(styleName);
        String kind = Paragraph.NO_LIST;
        String listFormat = "";
        int listLevel = 0;
        int start = 0;
        OdfFrames.KeptList keptList = null;
        Picture listPicture = null;
        if (list != null) {
            Style ps = styleName == null ? null : styles.get(styleName);
            String ls = list.style != null ? list.style : ps == null ? null : ps.listStyle;
            if (ls != null) {
                usedLists.add(ls);
            }
            String[] kinds = ls == null ? null : listStyles.get(ls);
            kind = kinds == null || kinds[list.level] == null ? Paragraph.BULLET
                    : kinds[list.level];
            listLevel = list.level;
            String[] fs = ls == null ? null : listStyleFormats.get(ls);
            listFormat = fs == null || fs[list.level] == null ? "" : fs[list.level];
            start = Paragraph.NUMBERED.equals(kind) ? list.start : 0;
            keptList = ls == null ? null : keptList(ls, kinds, fs);
            Picture[] pics = ls == null ? null : listPictures.get(ls);
            listPicture = pics == null || !Paragraph.BULLET.equals(kind) ? null : pics[list.level];
        }
        closeIndexMarks(p, null);
        // deleted text keeps its trailing spaces: a deletion of white space alone (a `text:s`)
        // is otherwise read as nothing, and its changed region is dropped on save
        RichText text = readingDeletion ? p.text.build() : trimEnd(p.text.build(), p.explicitEnd);
        // a paragraph holding only a picture stays a paragraph, as the Word reader keeps it:
        // its style and spacing are the picture's line, and a floating object's is its anchor.
        // Only the paragraph our writer made for a picture block is that block again.
        if (pictureBlock && text.length() == 1 && text.objectAt(0) instanceof Picture
                && Paragraph.NO_LIST.equals(kind) && !heading && p.bookmarks.isEmpty()) {
            out.add((Picture) text.objectAt(0));
            return;
        }
        out.add(new Paragraph(p.id, styleName(styleName, level), props.align, kind, listLevel,
                start, props.before == null ? 0 : props.before.floatValue(),
                props.after == null ? 0 : props.after.floatValue(),
                props.indent == null ? 0 : Math.max(0, props.indent.floatValue()),
                props.spacing == null ? 1 : props.spacing.floatValue(),
                props.pageBreak != null && props.pageBreak.booleanValue(),
                props.keepNext != null && props.keepNext.booleanValue(), text)
                .withIndents(props.indent == null ? 0 : Math.max(0, props.indent.floatValue()),
                        props.firstLine == null ? 0 : props.firstLine.floatValue(),
                        props.rightIndent == null ? 0 : Math.max(0,
                        props.rightIndent.floatValue()))
                .withTabs(props.tabs).withListFormat(listFormat)
                .withKeepLines(props.keepLines != null && props.keepLines.booleanValue())
                .withWidowControl(props.widow == null || props.widow.booleanValue())
                .withColumnBreak(props.columnBreak != null && props.columnBreak.booleanValue())
                .withBookmarks(p.bookmarks)
                .withDropCap(props.dropCap == null ? 0 : props.dropCap.intValue(),
                        props.dropCapMargin != null && props.dropCapMargin.booleanValue())
                .withDirection(props.rtl == null ? Paragraph.DIRECTION_INHERIT
                        : props.rtl.booleanValue() ? Paragraph.DIRECTION_RTL : Paragraph.DIRECTION_LTR)
                .withShading(props.shading == null ? -1 : props.shading.intValue())
                .withBorders(props.border == null ? 0 : props.border[0], props.border == null ? 0 : props.border[1],
                        props.border == null ? 0.5f : props.border[2] / 8f)
                .withOutlineLevel(level > 0 ? (styleName != null && customHeading(styleName(styleName, 0))
                        ? Math.min(9, level) : 0) : outlineOf(styleName)).withOdfList(keptList)
                .withListPicture(listPicture)
                .withOdfFill(ownFill(styleName), props.shading == null ? -1 : props.shading.intValue())
                .withOdfNoTabs(props.tabs != null && props.tabs.isEmpty())
                .withOdfNoImage(ownNoImage(styleName))
                .withOdfMarkText(ownText(styleName)));
    }

    /// The kept form of list style `ls` when it has a picture bullet, made once per style, or
    /// null: the style goes back verbatim, with its pictures, while a paragraph's list is unedited.
    /// The kept form of the start tag of the `text:section` the scanner is on, or null when it
    /// cannot be kept.
    private OdfFrames.Kept keptSection(XmlScanner x) {
        StringBuilder b = startTag(x);
        if (frames == null) {
            frames = new OdfFrames(parts);
        }
        return frames.keep(b.toString());
    }

    // the text:section-source of the section being read, see SectionBreak#getSubDocument()
    private String sectionSource;

    // whether the file is a master document (.odm), written back as one
    private boolean master;

    private static final String[] INDEXES = {"table-of-content", "alphabetical-index",
        "illustration-index", "table-index", "object-index", "user-index", "bibliography"};

    private static boolean isIndex(String n) {
        for (String i : INDEXES) {
            if (i.equals(n)) {
                return true;
            }
        }
        return false;
    }

    /// Reads a table of contents or other index of the body. Its generated body is read as
    /// blocks; its start tag and its source (the template an update regenerates the body from)
    /// go back as they were read, around those blocks, the way a section's start tag does.
    private void keptIndex(XmlScanner x, List<Block> out) throws IOException {
        StringBuilder head = startTag(x);
        List<Block> inner = new ArrayList<Block>();
        boolean body = false;
        int nestedBefore = nestedSections;
        for (int f = x.next(); f != XmlScanner.END && f != XmlScanner.EOF; f = x.next()) {
            if (f != XmlScanner.START) {
                continue;
            }
            String c = x.name;
            if (!body && c.endsWith("-source")) {
                head.append(x.rawElement());
            } else if (!body && "index-body".equals(c) && x.attrCount() == 0) {
                head.append('<').append(x.qname).append('>');
                sectionDepth++;
                titlePending = true;
                titleTag = null;
                content(x, inner, null);
                titlePending = false;
                sectionDepth--;
                body = true;
            } else if ("index-body".equals(c)) {
                content(x, inner, null);
            } else {
                x.skipElement();
            }
        }
        if (frames == null) {
            frames = new OdfFrames(parts);
        }
        OdfFrames.Kept k = body && nestedSections == nestedBefore ? frames.keep(head.toString())
                : null;
        if (head.indexOf("<text:table-of-content") == 0) {
            // with the index kept, its marks write nothing; otherwise a writer makes it anew
            tocMarks(head.toString(), inner, titleTag == null ? 0 : titleEnd, k != null);
        }
        if (k == null) {
            out.addAll(inner);
            return;
        }
        PageSpec around = pageNow();
        OdfFrames.Kept titled = titleTag == null ? null : frames.keep(head + titleTag);
        if (titled != null) {
            // the title between its own tags, then the rest of the body under the index
            out.add(new SectionBreak(ids.next('p'), around, false).withOdfSection(titled));
            out.addAll(inner.subList(0, titleEnd));
            out.add(new SectionBreak(ids.next('p'), around, false).withOdfSection(
                    new OdfFrames.Kept(INDEX_REST + head, k.styles, k.parts, k.types)));
            out.addAll(inner.subList(titleEnd, inner.size()));
            titleTag = null;
            out.add(new SectionBreak(ids.next('p'), around, false).withOdfSection(
                    new OdfFrames.Kept("", k.styles, k.parts, k.types)));
            return;
        }
        titleTag = null;
        out.add(new SectionBreak(ids.next('p'), around, false).withOdfSection(k));
        out.addAll(inner);
        out.add(new SectionBreak(ids.next('p'), around, false).withOdfSection(
                new OdfFrames.Kept("", k.styles, k.parts, k.types)));
    }

    // a table of contents is a TOC field over its entries: the instruction it was written
    // with (cn1:instruction), or one made from its source; the marks write nothing, since the
    // index is kept as it was read
    private static void tocMarks(String head, List<Block> inner, int from, boolean kept) {
        int last = inner.size() - 1;
        if (from > last || !(inner.get(from) instanceof Paragraph)
                || !(inner.get(last) instanceof Paragraph)) {
            return;
        }
        String ins = attrValue(head, "cn1:instruction=\"");
        if (ins == null) {
            String lv = attrValue(head, "text:outline-level=\"");
            int n = 0;
            for (int i = 0; lv != null && i < lv.length() && n < 100; i++) {
                char c = lv.charAt(i);
                if (c >= '0' && c <= '9') {
                    n = n * 10 + (c - '0');
                }
            }
            n = Math.max(1, Math.min(9, n == 0 ? 3 : n));
            ins = "TOC \\o \"1-" + n + "\""
                    + (head.indexOf("index-entry-link-start") >= 0 ? " \\h" : "")
                    + (head.indexOf("text:use-outline-level=\"false\"") >= 0 ? "" : " \\u");
        }
        Paragraph a = (Paragraph) inner.get(from);
        FieldMark begin = kept ? new FieldMark(ins, false, null, "") : new FieldMark(ins, false, null);
        inner.set(from, a.withText(RichText.of(begin, TextStyle.DEFAULT).append(a.text)));
        Paragraph z = (Paragraph) inner.get(last);
        inner.set(last, z.withText(z.text.append(RichText.of(kept ? new FieldMark(null, false, null, "")
                : new FieldMark(null, false, null), TextStyle.DEFAULT))));
    }

    // an attribute's value in kept markup, unescaped, or null
    private static String attrValue(String xml, String key) {
        int at = xml.indexOf(key);
        if (at < 0) {
            return null;
        }
        int start = at + key.length();
        int end = xml.indexOf('"', start);
        if (end < 0) {
            return null;
        }
        String v = xml.substring(start, end);
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '&') {
                int semi = v.indexOf(';', i);
                String ent = semi < 0 ? "" : v.substring(i + 1, semi);
                char r = "quot".equals(ent) ? '"' : "amp".equals(ent) ? '&' : "lt".equals(ent) ? '<'
                        : "gt".equals(ent) ? '>' : "apos".equals(ent) ? '\'' : 0;
                if (r != 0) {
                    o.append(r);
                    i = semi;
                    continue;
                }
            }
            o.append(c);
        }
        return o.toString();
    }

    /// Marks a kept index start that only continues an index whose title just closed: the
    /// writer writes nothing for it and closes the index after the blocks that follow.
    static final String INDEX_REST = "<!--cn1:index-rest-->";

    // the start tag of the title of the index being read, the number of its blocks, and
    // whether the next element of the index body may be that title
    private String titleTag;
    private int titleEnd;
    private boolean titlePending;

    private static StringBuilder startTag(XmlScanner x) {
        StringBuilder b = new StringBuilder("<").append(x.qname);
        for (int i = 0; i < x.attrCount(); i++) {
            b.append(' ').append(x.attrName(i)).append("=\"");
            XmlText.escape(b, x.attrValue(i));
            b.append('"');
        }
        return b.append('>');
    }

    // The picture of a list-level-style-image the scanner is on, at the size its level
    // properties draw it, or null when the package lacks the image. Consumes the element.
    private Picture bulletPicture(XmlScanner lx) throws IOException {
        String href = lx.attr("xlink:href");
        String w = null;
        String h = null;
        int depth = 1;
        while (depth > 0) {
            int e = lx.next();
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e == XmlScanner.START) {
                depth++;
                if ("list-level-properties".equals(lx.name)) {
                    w = lx.attr("fo:width");
                    h = lx.attr("fo:height");
                }
            } else if (e == XmlScanner.END) {
                depth--;
            }
        }
        if (href == null) {
            return null;
        }
        byte[] data = parts.get(href.startsWith("./") ? href.substring(2) : href);
        if (data == null) {
            return null;
        }
        float[] size = OdfText.imageSize(data);
        float fw = OdfText.length(w, size == null ? 9 : size[0]);
        float fh = OdfText.length(h, size == null ? 9 : size[1]);
        return fw > 0 && fh > 0 ? new Picture(ids.next('i'), data, null, fw, fh, null) : null;
    }

    private OdfFrames.KeptList keptList(String ls, String[] kinds, String[] formats) {
        String raw = pictureLists.get(ls);
        if (raw == null) {
            return null;
        }
        if (keptLists.containsKey(ls)) {
            return keptLists.get(ls);
        }
        if (frames == null) {
            frames = new OdfFrames(parts);
        }
        OdfFrames.Kept kept = frames.keep(raw);
        String[] ks = new String[10];
        String[] fs = new String[10];
        for (int i = 0; i < 10; i++) {
            ks[i] = kinds == null || kinds[i] == null ? Paragraph.BULLET : kinds[i];
            fs[i] = formats == null || formats[i] == null ? "" : formats[i];
        }
        OdfFrames.KeptList k = kept == null ? null : new OdfFrames.KeptList(kept, ks, fs);
        keptLists.put(ls, k);
        return k;
    }

    // A style name that is neither ours nor a generic heading, so a text:h naming it keeps it.
    private static boolean customHeading(String name) {
        return !"Normal".equals(name) && !name.startsWith("Heading") && !"Title".equals(name)
                && !"Quote".equals(name) && !"Code".equals(name);
    }

    // The outline level the paragraph's style chain declares, for a paragraph that is not a heading.
    private int outlineOf(String name) {
        Integer[] outline = new Integer[1];
        namedStyle(name, outline);
        if (outline[0] == null || styleName(name, 0).startsWith("Heading")) {
            return 0;
        }
        return Math.max(0, Math.min(9, outline[0].intValue()));
    }

    private static RichText trimEnd(RichText t, int keep) {
        int end = t.length();
        String s = t.plainText();
        // spaces inside a link are its text (a link may hold nothing else), so they stay
        while (end > keep && s.charAt(end - 1) == ' ' && t.objectAt(end - 1) == null
                && !linked(t, end - 1)) {
            end--;
        }
        return end == t.length() ? t : t.substring(0, end);
    }

    private static boolean linked(RichText t, int at) {
        String l = t.styleAt(at).link;
        return l != null && l.length() > 0;
    }

    private TextStyle style(DocxReader.Props p, String link, Revision revision) {
        String font = p.font == null ? "Serif" : p.font;
        if ("Times New Roman".equals(font) || "Liberation Serif".equals(font)) {
            font = "Serif";
        } else if ("Arial".equals(font) || "Liberation Sans".equals(font)) {
            font = "SansSerif";
        } else if ("Courier New".equals(font) || "Liberation Mono".equals(font)) {
            font = "Monospace";
        }
        return new TextStyle(font, p.size == null ? 12 : p.size.floatValue(),
                p.color == null ? TextStyle.DEFAULT.color : p.color.intValue(),
                Boolean.TRUE.equals(p.bold), Boolean.TRUE.equals(p.italic),
                Boolean.TRUE.equals(p.underline), Boolean.TRUE.equals(p.strike),
                p.background == null ? TextStyle.NO_BACKGROUND : p.background.intValue(), link,
                p.script, revision)
                .withEffect(p.effectsOn | (Boolean.TRUE.equals(p.hidden) ? TextStyle.HIDDEN : 0), true)
                .withSpacing(p.spacing == null ? 0 : p.spacing.floatValue())
                .withPosition(p.positionPercent == null ? 0
                        : p.positionPercent.floatValue() * (p.size == null ? 12 : p.size.floatValue()) / 100)
                .withScale(p.scale == null ? 100 : p.scale.intValue())
                .withRuby(p.ruby)
                .withEnclose(p.enclose == null ? TextStyle.ENCLOSE_NONE : p.enclose.intValue())
                .withCharStyle(p.charStyle).withThemeRefs(p.themeColor, p.themeFill)
                .withLanguage(ownLanguage(p.language))
                .withOdfRuby(p.ruby == null || p.ruby.length() == 0 ? null : p.rubyOdf);
    }

    /// The language a style states for its text, or the nearest parent's; null when none.
    private String styleLanguage(Style st) {
        for (int guard = 0; st != null && guard < 64; guard++) {
            if (st.run != null && st.run.language != null) {
                return st.run.language;
            }
            st = st.parent == null ? null : styles.get(st.parent);
        }
        return null;
    }

    /// A run's language when it differs from the document's default one, else null: the
    /// default reaches every run through the style chain, and a writer states it once there.
    private String ownLanguage(String language) {
        if (language == null) {
            return null;
        }
        Style d = styles.get("!default-paragraph");
        String base = d == null || d.run == null ? null : d.run.language;
        return language.equals(base) ? null : language;
    }

    /// Reads mixed content to the end of the current element.
    /// A `text:ruby`: the base text with its phonetic guide.
    private void ruby(XmlScanner x, Para p, DocxReader.Props props) throws IOException {
        DocxReader.Props q = props.copy();
        String rubyStyle = x.attr("style-name");
        q.rubyOdf = rubyStyle == null ? null : rubyStyles.get(rubyStyle);
        StringBuilder base = new StringBuilder();
        StringBuilder guide = new StringBuilder();
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("ruby-base".equals(x.name)) {
                rubyText(x, base, q);
            } else if ("ruby-text".equals(x.name)) {
                rubyText(x, guide, null);
            } else {
                x.skipElement();
            }
        }
        q.ruby = guide.toString();
        if (base.length() > 0) {
            p.add(base.toString(), q);
            p.space = base.charAt(base.length() - 1) == ' ';
        }
    }

    private void rubyText(XmlScanner x, StringBuilder b, DocxReader.Props q) throws IOException {
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e == XmlScanner.TEXT) {
                b.append(x.text);
            } else if (e == XmlScanner.START) {
                if ("span".equals(x.name) && q != null) {
                    q.overlay(runOf(x.attr("style-name")));
                }
                if ("s".equals(x.name)) {
                    b.append(' ');
                    x.skipElement();
                } else {
                    rubyText(x, b, q);
                }
            }
        }
    }

    /// A LibreOffice inline content control (`loext:content-control`). One holding only text
    /// becomes a [ContentControl] that remembers its attributes; one holding anything else (a
    /// reference mark, a field) is read as its content, the control itself not modelled.
    private void contentControl(XmlScanner x, Para p, DocxReader.Props props) throws IOException {
        StringBuilder attrs = new StringBuilder();
        for (int i = 0; i < x.attrCount(); i++) {
            attrs.append(' ').append(x.attrName(i)).append("=\"");
            XmlText.escape(attrs, x.attrValue(i));
            attrs.append('"');
        }
        String plain = x.attr("plain-text");
        String alias = x.attr("alias");
        String tag = x.attr("tag");
        boolean placeholder = "true".equals(x.attr("showing-place-holder"));
        boolean special = x.attr("checkbox") != null || x.attr("dropdown") != null
                || x.attr("picture") != null || x.attr("date-format") != null
                || x.attr("combobox") != null;
        String raw = x.rawElement();
        StringBuilder text = new StringBuilder();
        String spanStyle = null;
        boolean simple = !special;
        XmlScanner sx = new XmlScanner(new ByteArrayInputStream(StringUtil.getBytes(raw)), budget);
        sx.next();
        for (int e = sx.next(); simple && e != XmlScanner.END && e != XmlScanner.EOF; e = sx.next()) {
            if (e == XmlScanner.TEXT) {
                text.append(sx.text);
            } else if (e == XmlScanner.START) {
                if ("span".equals(sx.name) && spanStyle == null) {
                    spanStyle = sx.attr("style-name");
                    text.append(sx.elementText());
                } else if (isMark(sx.name)) {
                    // the paragraph keeps a bookmark or reference mark by name, so one inside
                    // the control (tdf148294) is read into it and the control stays a control
                    sx.skipElement();
                } else {
                    simple = false;
                }
            }
        }
        sx = new XmlScanner(new ByteArrayInputStream(StringUtil.getBytes(raw)), budget);
        sx.next();
        if (!simple || text.length() == 0) {
            spans(sx, p, props);
            return;
        }
        marksIn(raw, p);
        DocxReader.Props inner = props.copy();
        if (spanStyle != null) {
            inner.overlay(runOf(spanStyle));
        }
        String t = text.toString();
        ContentControl c = new ContentControl("true".equals(plain) ? ContentControl.PLAIN_TEXT
                : ContentControl.RICH_TEXT, tag, alias, placeholder ? "" : t,
                placeholder ? t : null, null, null, null, false, false, false, false)
                .withOdfStart(attrs.toString());
        p.text.append(c, style(inner, p.link, p.revision));
        p.space = false;
    }

    private void spans(XmlScanner x, Para p, DocxReader.Props props) throws IOException {
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e == XmlScanner.TEXT) {
                text(p, x.text, props);
                continue;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if ("ruby".equals(n)) {
                ruby(x, p, props);
            } else if ("content-control".equals(n)) {
                contentControl(x, p, props);
            } else if ("span".equals(n)) {
                DocxReader.Props inner = props.copy();
                inner.overlay(runOf(x.attr("style-name")));
                spans(x, p, inner);
            } else if ("a".equals(n) && "draw:a".equals(x.qname)) {
                Picture pic = linkedDrawing(x);
                if (pic != null) {
                    p.text.append(pic, style(props, p.link, p.revision));
                    p.space = false;
                }
            } else if ("a".equals(n)) {
                String saved = p.link;
                String href = x.attr("href");
                p.link = href == null ? "" : href;
                StringBuilder attrs = new StringBuilder();
                for (int i = 0; i < x.attrCount(); i++) {
                    attrs.append(' ').append(x.attrName(i)).append("=\"");
                    XmlText.escape(attrs, x.attrValue(i));
                    attrs.append('"');
                }
                int before = p.text.length();
                spans(x, p, props);
                p.link = saved;
                if (p.text.length() == before && href != null) {
                    // a link with no text: Word's HYPERLINK field with an empty result, written
                    // back as the empty link it was read from
                    p.text.append(new Field("HYPERLINK \"" + href + "\"", "", false)
                            .withOdfElement("a", attrs.toString()), style(props, saved, p.revision));
                }
            } else if ("s".equals(n)) {
                int c = Math.max(1, Math.min(1000, x.intAttr("c", 1)));
                StringBuilder b = new StringBuilder();
                for (int i = 0; i < c; i++) {
                    b.append(' ');
                }
                p.add(b.toString(), props);
                p.explicitEnd = p.text.length();
                p.space = false;
                x.skipElement();
            } else if ("tab".equals(n)) {
                p.add("\t", props);
                p.explicitEnd = p.text.length();
                p.space = false;
                x.skipElement();
            } else if ("line-break".equals(n)) {
                p.add("\n", props);
                p.space = true;
                x.skipElement();
            } else if (mark(x, p)) {
                continue;
            } else if ("note".equals(n)) {
                note(x, p, props);
            } else if ("custom-shape".equals(n) && x.attr("name") != null
                    && x.attr("name").indexOf("WaterMarkObject") >= 0) {
                String t = shapeText(x);
                if (t.length() > 0) {
                    watermark = t;
                }
                sawWatermark = true;
            } else if ("g".equals(n) && x.attr("cn1drawing") != null) {
                Picture pic = graphicGroup(x);
                if (pic != null) {
                    p.text.append(pic, style(props, p.link, p.revision));
                    p.space = false;
                }
            } else if ("frame".equals(n) || "custom-shape".equals(n)) {
                frameEquation = null;
                // the frame is read once as markup and the model parsed from that markup, so
                // an unedited frame goes back verbatim; nested frames are never captured again
                Picture pic = keptFrame(x, n);
                if (frameEquation != null) {
                    p.text.append(new Equation(frameEquation, frameDisplay, true),
                            style(props, p.link, p.revision));
                    p.space = false;
                    frameEquation = null;
                } else if (pic != null) {
                    p.text.append(pic, style(props, p.link, p.revision));
                    p.space = false;
                }
            } else if (otherShape(n)) {
                if (frames == null) {
                    frames = new OdfFrames(parts);
                }
                String raw = x.rawElement();
                Picture pic = placeholder(raw, frames.keep(raw));
                if (pic != null) {
                    p.text.append(pic, style(props, p.link, p.revision));
                    p.space = false;
                }
            } else if ("annotation".equals(n)) {
                annotation(x, p);
            } else if ("annotation-end".equals(n)) {
                Comment c = openComments.remove(x.attr("name"));
                int at = c == null ? -1 : commentIndex(c.id);
                if (at >= 0) {
                    c = comments.get(at);
                    Comment ranged = c.withAnchors(c.startId, c.start, p.id, p.text.length());
                    ranged.odfRanged = true;
                    comments.set(at, ranged);
                }
                x.skipElement();
            } else if ("change-start".equals(n)) {
                p.revision = changes.get(x.attr("change-id"));
                regionComments = null;
                if (p.revision != null && Revision.INSERT.equals(p.revision.kind)) {
                    regionPara = p.id;
                    regionLength = p.text.length();
                    regionComments = new ArrayList<String>();
                }
                x.skipElement();
            } else if ("change-end".equals(n)) {
                if (regionComments != null && p.revision != null && p.id.equals(regionPara)
                        && p.text.length() == regionLength) {
                    for (String id : regionComments) {
                        int at = commentIndex(id);
                        if (at >= 0) {
                            comments.set(at, comments.get(at).withRevision(p.revision));
                        }
                    }
                }
                regionComments = null;
                p.revision = null;
                x.skipElement();
            } else if ("change".equals(n)) {
                Revision r = changes.get(x.attr("change-id"));
                RichText deleted = deletions.get(x.attr("change-id"));
                if (r != null && deleted != null && withObject(deleted)
                        && !flattenedDeletions.contains(x.attr("change-id"))) {
                    // a deleted field, field mark or note: every run as itself, each carrying
                    // the deletion, so the object stays an object a writer can put back
                    for (int i = 0; i < deleted.runCount(); i++) {
                        Inline o = deleted.runObject(i);
                        if (o != null) {
                            p.text.append(o, deleted.runStyle(i).withRevision(r));
                        } else {
                            p.text.append(deleted.runText(i), deleted.runStyle(i).withRevision(r));
                        }
                    }
                } else if (r != null && deleted != null && withObject(deleted)) {
                    // a deleted field or placeholder: its shown text as one deleted run, whose
                    // region the writer puts back as it was read while that text is unchanged
                    p.text.append(deletedText(deleted), deleted.runStyle(0).withRevision(r));
                } else if (r != null && deleted != null) {
                    for (int i = 0; i < deleted.runCount(); i++) {
                        if (deleted.runObject(i) == null) {
                            p.text.append(deleted.runText(i), deleted.runStyle(i).withRevision(r));
                        }
                    }
                }
                x.skipElement();
            } else if ("fieldmark-start".equals(n) || "fieldmark".equals(n)) {
                // a Word form field or field kept by LibreOffice: its own markup, with the
                // field code and form data Word needs derived from it
                boolean point = "fieldmark".equals(n);
                String type = x.attr("type");
                boolean whole = "true".equals(x.attr("whole"));
                String raw = x.rawElement();
                String instruction = fieldmarkInstruction(type, raw);
                if (whole) {
                    // a field our writer held whole: one field again once its end is read
                    p.wholeField = p.text.runCount();
                    p.wholeInstruction = instruction;
                    p.wholeFormData = fieldmarkFormData(instruction, raw);
                }
                p.text.append(new FieldMark(instruction, false, fieldmarkFormData(instruction, raw),
                        raw), style(props, p.link, p.revision));
                if (point) {
                    if (!closeWholeField(p)) {
                        p.text.append(new FieldMark(null, false, null, ""), style(props, p.link, p.revision));
                    }
                }
                p.space = false;
            } else if ("fieldmark-end".equals(n)) {
                String raw = x.rawElement();
                if (!closeWholeField(p)) {
                    p.text.append(new FieldMark(null, false, null, raw),
                            style(props, p.link, p.revision));
                }
            } else if ("text-input".equals(n) && x.attr("cn1:control") != null) {
                ContentControl c = new ContentControl(ContentControl.typeOf(x.attr("cn1:control")),
                        x.attr("cn1:tag"), x.attr("description"), x.attr("cn1:text"),
                        x.attr("cn1:placeholder"), ContentControl.splitItems(x.attr("cn1:items")),
                        x.attr("cn1:date-format"), x.attr("cn1:gallery"),
                        "true".equals(x.attr("cn1:checked")), "true".equals(x.attr("cn1:lock-content")),
                        "true".equals(x.attr("cn1:lock-control")), false);
                x.skipElement();
                p.text.append(c, style(props, p.link, p.revision));
                p.space = false;
            } else if ("text-input".equals(n) || "drop-down".equals(n)) {
                p.text.append(inputField(x, n), style(props, p.link, p.revision));
                p.space = false;
            } else if (isField(n)) {
                String instruction = x.attr("cn1:instruction");
                if (instruction == null && "database-display".equals(n)) {
                    String column = x.attr("column-name");
                    instruction = "MERGEFIELD \"" + (column == null ? "" : column) + "\"";
                }
                boolean fixed = "true".equals(x.attr("fixed"));
                String dataStyle = x.attr("data-style-name");
                String odfAttributes = null;
                if (n.startsWith("variable-")) {
                    String name = x.attr("name");
                    if (instruction == null) {
                        instruction = fieldInstruction(n) + " " + (name == null ? "" : name);
                    }
                    odfAttributes = fieldAttributes(x);
                } else if ("bookmark-ref".equals(n) || "reference-ref".equals(n)
                        || "sequence-ref".equals(n)) {
                    String fmt = x.attr("reference-format");
                    if ("reference-ref".equals(n) && x.attr("ref-name") != null) {
                        referenceTargets.add(x.attr("ref-name"));
                    } else if ("sequence-ref".equals(n) && x.attr("ref-name") != null) {
                        // a caption number's reference: the writer names the element again
                        referenceTargets.add(SEQUENCE_TARGET + x.attr("ref-name"));
                    }
                    if (instruction == null) {
                        instruction = referenceInstruction(x.attr("ref-name"), fmt);
                    }
                    if (fmt != null && !"page".equals(fmt) && !"number".equals(fmt)
                            && !"text".equals(fmt)) {
                        // a format Word has no switch for (chapter, caption, direction...)
                        StringBuilder a = new StringBuilder(" text:reference-format=\"");
                        XmlText.escape(a, fmt);
                        odfAttributes = a.append('"').toString();
                    }
                }
                String odfElement = null;
                if (odfAttributes == null && keepsOdfElement(n)) {
                    odfElement = n;
                    odfAttributes = fieldAttributes(x);
                    String numFormat = x.attr("style:num-format");
                    if ("page-count-range".equals(n) && numFormat != null) {
                        // LibreOffice's page count of a section keeps its own numbering
                        StringBuilder a = new StringBuilder(odfAttributes).append(" style:num-format=\"");
                        XmlText.escape(a, numFormat);
                        odfAttributes = a.append('"').toString();
                    }
                    if (instruction == null && "note-ref".equals(n) && x.attr("ref-name") != null) {
                        instruction = "NOTEREF " + x.attr("ref-name");
                    } else if (instruction == null && ("user-field-get".equals(n) || "user-field-input".equals(n))
                            && x.attr("name") != null) {
                        instruction = "DOCVARIABLE " + x.attr("name");
                    }
                }
                String shown;
                String listeners = null;
                if ("execute-macro".equals(odfElement)) {
                    // its macro binding is kept as markup and written back; nothing runs it
                    String[] parts = macroFieldContent(x);
                    shown = parts[0];
                    listeners = parts[1];
                } else {
                    shown = x.elementText();
                }
                Field field = new Field(instruction != null ? instruction : fieldInstruction(n), shown, fixed);
                if (dataStyle != null) {
                    field = field.withOdfDataStyle(dataStyle, dataStyles.get(dataStyle));
                }
                if (odfElement != null) {
                    field = field.withOdfElement(odfElement, odfAttributes, listeners);
                } else if (odfAttributes != null) {
                    field = field.withOdfAttributes(odfAttributes);
                }
                p.text.append(field, style(props, p.link, p.revision));
                p.space = false;
            } else if (referenceField(n, x, p, props)) {
                p.space = false;
            } else if ("alphabetical-index-mark-start".equals(n)) {
                // a range: its entry is the text the range spans, known at its end
                if (p.openMarks == null) {
                    p.openMarks = new ArrayList<Object>();
                }
                String id = x.attr("id");
                p.openMarks.add(id == null ? "" : id);
                p.openMarks.add(Integer.valueOf(p.text.runCount()));
                p.openMarks.add(fieldAttributes(x));
                x.skipElement();
                p.text.append(new Field("XE", "", false), style(props, p.link, p.revision));
            } else if ("alphabetical-index-mark-end".equals(n)) {
                String id = x.attr("id");
                String attrs = fieldAttributes(x);
                x.skipElement();
                closeIndexMarks(p, id == null ? "" : id);
                // the end of the range, which only OpenDocument writes
                p.text.append(new Field("", "", false).withOdfElement(n, attrs),
                        style(props, p.link, p.revision));
            } else if ("toc-mark".equals(n) || "toc-mark-start".equals(n) || "toc-mark-end".equals(n)) {
                // a table of contents entry the text marks, which Word has no field for here:
                // kept as the empty element it was, its level, id and entry text with it
                String attrs = fieldAttributes(x);
                x.skipElement();
                p.text.append(new Field("", "", false).withOdfElement(n, attrs),
                        style(props, p.link, p.revision));
            } else if (("meta".equals(n) || "meta-field".equals(n))
                    && (x.attr("id") != null || "meta".equals(n) && rdfaMeta(x))) {
                // in-content metadata: its xml:id is what manifest.rdf states facts about, so
                // a plain-text one stays the element it was, by that id; one holding markup
                // reads its content as before and loses only the anchor. Plain text includes
                // the text:s and text:tab that spell its white space, which a text:meta-field
                // (tdf160877, whitespace.odt) commonly holds.
                // A text:meta with no xml:id but RDFa attributes (xhtml:about, xhtml:property)
                // states its facts in place, so it is kept the same way by every attribute it
                // has; the bookmarks and reference marks it holds go to the paragraph, which
                // keeps those by name (test_rdfmeta).
                String id = x.attr("id");
                StringBuilder a = new StringBuilder();
                if (id != null) {
                    a.append(" xml:id=\"");
                    XmlText.escape(a, id);
                    a.append('"');
                } else {
                    for (int i = 0; i < x.attrCount(); i++) {
                        a.append(' ').append(x.attrName(i)).append("=\"");
                        XmlText.escape(a, x.attrValue(i));
                        a.append('"');
                    }
                }
                String raw = x.rawElement();
                String plain = plainMetaText(raw, id == null);
                if (plain != null) {
                    if (id == null) {
                        marksIn(raw, p);
                    }
                    p.text.append(new Field("", plain, false)
                            .withOdfElement(n, a.toString()),
                            style(props, p.link, p.revision));
                } else {
                    XmlScanner inner = new XmlScanner(new ByteArrayInputStream(raw.getBytes("UTF-8")));
                    // to the meta element itself
                    int ev = inner.next();
                    while (ev != XmlScanner.START) {
                        ev = inner.next();
                    }
                    spans(inner, p, props);
                }
            } else if ("ruby".equals(n) || "meta".equals(n) || "sequence".equals(n)
                    || "bibliography-mark".equals(n)) {
                spans(x, p, props);
            } else {
                x.skipElement();
            }
        }
    }

    /// Whether the `text:meta` the scanner is on carries RDFa attributes of its own.
    private static boolean rdfaMeta(XmlScanner x) {
        for (int i = 0; i < x.attrCount(); i++) {
            if (x.attrName(i).startsWith("xhtml:")) {
                return true;
            }
        }
        return false;
    }

    /// Whether `n` is a bookmark or reference mark element, which the paragraph keeps by name.
    static boolean isMark(String n) {
        return "bookmark".equals(n) || "bookmark-start".equals(n) || "bookmark-end".equals(n)
                || "reference-mark".equals(n) || "reference-mark-start".equals(n)
                || "reference-mark-end".equals(n);
    }

    /// Reads the bookmark, reference mark or soft page break the scanner is on into the
    /// paragraph (marks are kept per paragraph by name, their ends implied), or answers false
    /// for any other element.
    private boolean mark(XmlScanner x, Para p) throws IOException {
        String n = x.name;
        if ("bookmark".equals(n) || "bookmark-start".equals(n)) {
            String name = x.attr("name");
            if (name != null && name.length() > 0) {
                p.bookmarks.add(name);
                if ("bookmark".equals(n)) {
                    pointBookmarks.add(name);
                }
            }
        } else if ("reference-mark".equals(n) || "reference-mark-start".equals(n)) {
            // a reference mark is a bookmark a reference-ref names; the writer writes it
            // as a reference mark again
            String name = x.attr("name");
            if (name != null && name.length() > 0) {
                p.bookmarks.add(name);
                referenceMarks.add(name);
                if ("reference-mark".equals(n)) {
                    pointBookmarks.add(name);
                }
            }
        } else if (!"soft-page-break".equals(n) && !"bookmark-end".equals(n)
                && !"reference-mark-end".equals(n)) {
            return false;
        }
        x.skipElement();
        return true;
    }

    /// Reads every bookmark and reference mark inside the element written whole in `raw` into
    /// the paragraph, and nothing else.
    private void marksIn(String raw, Para p) throws IOException {
        XmlScanner x = new XmlScanner(new ByteArrayInputStream(StringUtil.getBytes(raw)), budget);
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && isMark(x.name)) {
                mark(x, p);
            }
        }
    }

    /// The text of the `text:meta` or `text:meta-field` written whole in `raw`, with its
    /// `text:s` and `text:tab` spelled out, or null when it holds any other markup.
    static String plainMetaText(String raw) throws IOException {
        return plainMetaText(raw, false);
    }

    /// As [#plainMetaText(String)], passing over bookmarks and reference marks when `marks` is
    /// true: the paragraph keeps those by name, so they need not stay inside the element.
    static String plainMetaText(String raw, boolean marks) throws IOException {
        XmlScanner x = new XmlScanner(new ByteArrayInputStream(raw.getBytes("UTF-8")));
        int ev = x.next();
        while (ev != XmlScanner.START && ev != XmlScanner.EOF) {
            ev = x.next();
        }
        StringBuilder b = new StringBuilder();
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                return null;
            }
            if (e != XmlScanner.START) {
                b.append(x.text);
                continue;
            }
            if ("s".equals(x.name)) {
                int c = 1;
                String count = x.attr("c");
                if (count != null) {
                    try {
                        c = Math.max(1, Integer.parseInt(count.trim()));
                    } catch (NumberFormatException ignored) {
                        // one space, as ODF reads a malformed count
                    }
                }
                for (int i = 0; i < c; i++) {
                    b.append(' ');
                }
            } else if ("tab".equals(x.name)) {
                b.append('\t');
            } else if (!marks || !isMark(x.name)) {
                return null;
            }
            x.skipElement();
        }
        return b.toString();
    }

    /// Bibliography sources gathered from the marks that cite them.
    private final List<Source> sources = new ArrayList<Source>();

    /// A citation, caption number or index entry becomes the Word field it stands for; a
    /// bibliography mark also yields the source it describes. Answers false for anything else,
    /// and for a `text:meta` that is not one of ours.
    private boolean referenceField(String n, XmlScanner x, Para p, DocxReader.Props props)
            throws IOException {
        String instruction = x.attr("cn1:instruction");
        if ("bibliography-mark".equals(n)) {
            String tag = x.attr("identifier");
            if (tag == null || tag.length() == 0) {
                return false;
            }
            boolean known = false;
            for (Source s : sources) {
                known |= s.tag.equals(tag);
            }
            if (!known) {
                String t = x.attr("bibliography-type");
                sources.add(new Source(tag, "article".equals(t) ? Source.ARTICLE : "www".equals(t)
                        ? Source.WEB : "custom1".equals(t) ? Source.CASE : Source.BOOK,
                        x.attr("author"), x.attr("title"), x.attr("year"), x.attr("publisher"),
                        x.attr("url")));
            }
            if (instruction == null) {
                instruction = "CITATION " + tag;
            }
        } else if ("sequence".equals(n)) {
            String name = x.attr("name");
            if (instruction == null) {
                instruction = "SEQ " + (name == null ? "Figure" : name);
            }
            // its name, format, formula and the name its references use, as written
            String attrs = sequenceAttributes(x);
            Field f = new Field(instruction, x.elementText(), false);
            p.text.append(name == null ? f : f.withOdfAttributes(attrs), style(props, p.link, p.revision));
            return true;
        } else if ("alphabetical-index-mark".equals(n)) {
            if (instruction == null) {
                String term = x.attr("string-value");
                if (term == null) {
                    return false;
                }
                instruction = "XE \"" + term + "\"";
            }
        } else if (!"meta".equals(n) || instruction == null) {
            return false;
        }
        p.text.append(new Field(instruction, x.elementText(), false), style(props, p.link, p.revision));
        return true;
    }

    /// Gives the index mark opened with `id` (every open one when null) the term its range
    /// spans so far: a Word XE field carrying the OpenDocument start element.
    private static void closeIndexMarks(Para p, String id) {
        if (p.openMarks == null) {
            return;
        }
        for (int i = p.openMarks.size() - 3; i >= 0; i -= 3) {
            if (id == null || id.equals(p.openMarks.get(i))) {
                int run = ((Integer) p.openMarks.get(i + 1)).intValue();
                String attrs = (String) p.openMarks.get(i + 2);
                String term = p.text.textFrom(run + 1).trim();
                StringBuilder ins = new StringBuilder("XE \"");
                for (int c = 0; c < term.length(); c++) {
                    char ch = term.charAt(c);
                    if (ch != '"') {
                        ins.append(ch);
                    }
                }
                p.text.setObject(run, new Field(ins.append('"').toString(), "", false)
                        .withOdfElement("alphabetical-index-mark-start", attrs));
                p.openMarks.remove(i + 2);
                p.openMarks.remove(i + 1);
                p.openMarks.remove(i);
            }
        }
    }

    private static void text(Para p, String raw, DocxReader.Props props) {
        StringBuilder b = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                if (!p.space) {
                    b.append(' ');
                    p.space = true;
                }
            } else {
                b.append(c);
                p.space = false;
            }
        }
        p.add(b.toString(), props);
    }

    /// Prefix of a caption number's reference name in the reference targets, so the writer
    /// writes its reference as a `text:sequence-ref`.
    static final String SEQUENCE_TARGET = "sequence-ref:";

    /// The attributes of a `text:sequence` other than our own, each with a leading space.
    private static String sequenceAttributes(XmlScanner x) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < x.attrCount(); i++) {
            String a = x.attrName(i);
            if (!a.startsWith("cn1:") && !a.startsWith("xmlns")) {
                b.append(' ').append(a).append("=\"");
                XmlText.escape(b, x.attrValue(i));
                b.append('"');
            }
        }
        return b.toString();
    }

    /// Ends a field the writer held whole: the open mark becomes the field, its result the
    /// text read since. False, leaving the marks as read, when no such field is open or an
    /// object sits in its result.
    private static boolean closeWholeField(Para p) {
        int at = p.wholeField;
        p.wholeField = -1;
        if (at < 0 || at >= p.text.runCount() || p.text.hasObjectFrom(at + 1)) {
            return false;
        }
        Field f = new Field(DocxReader.unescape(p.wholeInstruction), p.text.textFrom(at + 1), false);
        if (p.wholeFormData != null && p.wholeFormData.length() > 0) {
            f = f.withDocxFormData(p.wholeFormData);
        }
        p.text.truncateRuns(at + 1);
        p.text.setObject(at, f);
        return true;
    }

    /// The Word field code of a field mark of OpenDocument type `type`: the last part of a
    /// `vnd.oasis.opendocument.field.FORMTEXT` style name, the code parameter of a field
    /// LibreOffice did not handle, or the type itself when it is a code already.
    static String fieldmarkInstruction(String type, String raw) {
        if (type == null || type.length() == 0) {
            return "FORMTEXT";
        }
        String prefix = "vnd.oasis.opendocument.field.";
        if (type.startsWith(prefix)) {
            String t = type.substring(prefix.length());
            if ("UNHANDLED".equals(t)) {
                List<String> code = fieldmarkParams(raw, "vnd.oasis.opendocument.field.code");
                return code.isEmpty() || code.get(0).length() == 0 ? "UNHANDLED" : code.get(0);
            }
            return t;
        }
        return type;
    }

    /// The values of every parameter named `name` in a field mark's markup, as escaped there.
    static List<String> fieldmarkParams(String raw, String name) {
        List<String> out = new ArrayList<String>();
        String key = "field:name=\"" + name + "\"";
        int at = raw.indexOf(key);
        while (at >= 0) {
            int start = raw.lastIndexOf('<', at);
            int end = raw.indexOf('>', at);
            if (start >= 0 && end > start) {
                String el = raw.substring(start, end);
                int v = el.indexOf("field:value=\"");
                if (v >= 0) {
                    int q = el.indexOf('"', v + 13);
                    if (q > v) {
                        out.add(el.substring(v + 13, q));
                    }
                }
            }
            at = raw.indexOf(key, at + key.length());
        }
        return out;
    }

    /// The Word form field data (`w:ffData`) a field mark describes, or null for a field that
    /// is not a form field. Values stay escaped: they go back into markup.
    static String fieldmarkFormData(String instruction, String raw) {
        boolean box = "FORMCHECKBOX".equals(instruction);
        boolean list = "FORMDROPDOWN".equals(instruction);
        if (!box && !list && !"FORMTEXT".equals(instruction)) {
            return null;
        }
        StringBuilder b = new StringBuilder("<w:ffData>");
        List<String> name = fieldmarkParams(raw, box ? "Checkbox_Name" : "Name");
        if (name.isEmpty()) {
            name = fieldmarkParams(raw, "Name");
        }
        if (!name.isEmpty()) {
            b.append("<w:name w:val=\"").append(name.get(0)).append("\"/>");
        }
        b.append("<w:enabled/><w:calcOnExit w:val=\"0\"/>");
        List<String> help = fieldmarkParams(raw, box ? "Checkbox_HelpText" : "Description");
        if (!help.isEmpty() && help.get(0).length() > 0) {
            b.append("<w:helpText w:type=\"text\" w:val=\"").append(help.get(0)).append("\"/>");
        }
        if (box) {
            List<String> checked = fieldmarkParams(raw, "Checkbox_Checked");
            boolean on = !checked.isEmpty() && "true".equals(checked.get(0));
            b.append("<w:checkBox><w:sizeAuto/><w:default w:val=\"").append(on ? '1' : '0')
                    .append("\"/></w:checkBox>");
        } else if (list) {
            b.append("<w:ddList>");
            List<String> selected = fieldmarkParams(raw, "Dropdown_Selected");
            if (!selected.isEmpty()) {
                b.append("<w:result w:val=\"").append(selected.get(0)).append("\"/>");
            }
            for (String e : fieldmarkParams(raw, "Dropdown_ListEntry")) {
                b.append("<w:listEntry w:val=\"").append(e).append("\"/>");
            }
            b.append("</w:ddList>");
        } else {
            b.append("<w:textInput/>");
        }
        return b.append("</w:ffData>").toString();
    }

    /// An OpenDocument input field (`text:text-input`) or list field (`text:drop-down`) as the
    /// Word form field it is: FORMTEXT or FORMDROPDOWN with the form data Word needs (the
    /// name, the description as help text, the list's entries and selection), written back
    /// as the element it was read from with its attributes. The list's labels are not kept
    /// apart: the writer rebuilds them from the form data, so both formats show one list.
    static Field inputField(XmlScanner x, String n) throws IOException {
        boolean list = "drop-down".equals(n);
        String attrs = fieldAttributes(x);
        String name = x.attr("name");
        String help = x.attr("description");
        List<String> entries = new ArrayList<String>();
        int selected = -1;
        StringBuilder shown = new StringBuilder();
        int depth = 1;
        while (depth > 0) {
            int e = x.next();
            if (e == XmlScanner.EOF) {
                break;
            }
            if (e == XmlScanner.START) {
                depth++;
                if (list && depth == 2 && "label".equals(x.name)) {
                    String v = x.attr("value");
                    if ("true".equals(x.attr("current-selected"))) {
                        selected = entries.size();
                    }
                    entries.add(v == null ? "" : v);
                }
            } else if (e == XmlScanner.END) {
                depth--;
            } else {
                shown.append(x.text);
            }
        }
        StringBuilder b = new StringBuilder("<w:ffData>");
        if (name != null) {
            b.append("<w:name w:val=\"");
            XmlText.escape(b, name);
            b.append("\"/>");
        }
        b.append("<w:enabled/><w:calcOnExit w:val=\"0\"/>");
        if (help != null && help.length() > 0) {
            b.append("<w:helpText w:type=\"text\" w:val=\"");
            XmlText.escape(b, help);
            b.append("\"/>");
        }
        if (list) {
            b.append("<w:ddList>");
            if (selected >= 0) {
                b.append("<w:result w:val=\"").append(selected).append("\"/>");
            }
            for (String v : entries) {
                b.append("<w:listEntry w:val=\"");
                XmlText.escape(b, v);
                b.append("\"/>");
            }
            b.append("</w:ddList>");
        } else {
            b.append("<w:textInput/>");
        }
        b.append("</w:ffData>");
        return new Field(list ? "FORMDROPDOWN" : "FORMTEXT", shown.toString(), false)
                .withDocxFormData(b.toString()).withOdfElement(n, attrs);
    }

    private static final String[] FIELDS = {"page-number", "PAGE", "page-count", "NUMPAGES",
        "date", "DATE", "time", "TIME", "title", "TITLE", "author-name", "AUTHOR",
        "initial-creator", "AUTHOR", "file-name", "FILENAME", "word-count", "NUMWORDS",
        "subject", "SUBJECT", "chapter", "STYLEREF 1", "sequence-ref", "REF",
        "database-display", "MERGEFIELD", "bookmark-ref", "REF", "reference-ref", "REF",
        "modification-date", "SAVEDATE", "creation-date", "CREATEDATE",
        "variable-set", "SET", "variable-input", "ASK", "variable-get", "DOCVARIABLE",
        "placeholder", "MACROBUTTON NoMacro", "conditional-text", "IF", "template-name", "TEMPLATE",
        "note-ref", "NOTEREF", "user-field-get", "DOCVARIABLE", "database-name", "DATABASE",
        "database-row-number", "MERGEREC", "database-next", "NEXT", "hidden-text", "IF",
        "dde-connection", "DDEAUTO", "execute-macro", "MACROBUTTON", "page-count-range", "SECTIONPAGES",
        "user-field-input", "DOCVARIABLE", "database-row-select", "NEXTIF"};

    /// The text of a text:execute-macro field and its office:event-listeners child as markup
    /// (null when it has none), reading to the field's end tag. The binding is data: it names
    /// the macro the field would run, and is written back as it was read.
    private static String[] macroFieldContent(XmlScanner x) throws IOException {
        StringBuilder text = new StringBuilder();
        String listeners = null;
        int depth = 1;
        while (depth > 0) {
            int e = x.next();
            if (e == XmlScanner.EOF) {
                break;
            }
            if (e == XmlScanner.START) {
                if (depth == 1 && "event-listeners".equals(x.name) && listeners == null) {
                    listeners = x.rawElement();
                } else {
                    depth++;
                }
            } else if (e == XmlScanner.END) {
                depth--;
            } else {
                text.append(x.text);
            }
        }
        return new String[] {text.toString(), listeners};
    }

    /// Whether field element `n` is one the writer cannot name from the Word instruction alone
    /// (an OpenDocument-only field, or one Word folds into a field of another name), so it is
    /// written back as the element it was read from while its instruction is unchanged.
    static boolean keepsOdfElement(String n) {
        return n.startsWith("sender-") || "placeholder".equals(n) || "conditional-text".equals(n)
                || "template-name".equals(n) || "note-ref".equals(n) || "chapter".equals(n)
                || "initial-creator".equals(n) || "user-field-get".equals(n)
                || "database-name".equals(n) || "database-row-number".equals(n)
                || "database-next".equals(n) || "hidden-text".equals(n)
                || "dde-connection".equals(n) || "execute-macro".equals(n)
                || "page-count-range".equals(n) || "user-field-input".equals(n)
                || "database-row-select".equals(n);
    }

    /// The attributes of a variable field as the file wrote them -- its name, value type,
    /// value, display and formula -- each with a leading space; the data style, the lock and
    /// our own instruction are carried by the field itself.
    private static String fieldAttributes(XmlScanner x) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < x.attrCount(); i++) {
            String a = x.attrName(i);
            if ((a.startsWith("text:") || a.startsWith("office:"))
                    && !"text:fixed".equals(a)) {
                b.append(' ').append(a).append("=\"");
                XmlText.escape(b, x.attrValue(i));
                b.append('"');
            }
        }
        return b.toString();
    }

    /// The Word instruction of a reference to bookmark or reference mark `name` shown in
    /// OpenDocument format `fmt`: PAGEREF for a page, REF with the number switch for a number.
    static String referenceInstruction(String name, String fmt) {
        String target = name == null ? "" : name;
        if (target.indexOf(' ') >= 0 || target.length() == 0) {
            target = "\"" + target + "\"";
        }
        return ("page".equals(fmt) ? "PAGEREF " : "REF ") + target
                + ("number".equals(fmt) ? " \\r" : "");
    }

    private static boolean isField(String n) {
        if (n.startsWith("sender-")) {
            return true;
        }
        for (int i = 0; i < FIELDS.length; i += 2) {
            if (FIELDS[i].equals(n)) {
                return true;
            }
        }
        return false;
    }

    private static String fieldInstruction(String n) {
        if (n.startsWith("sender-")) {
            return "USERADDRESS";
        }
        for (int i = 0; i < FIELDS.length; i += 2) {
            if (FIELDS[i].equals(n)) {
                return FIELDS[i + 1];
            }
        }
        return n;
    }

    private void note(XmlScanner x, Para p, DocxReader.Props props) throws IOException {
        String kind = "endnote".equals(x.attr("note-class")) ? Note.ENDNOTE : Note.FOOTNOTE;
        String mark = null;
        List<Block> body = new ArrayList<Block>();
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("note-citation".equals(x.name)) {
                String label = x.attr("label");
                String shown = x.elementText().trim();
                if (label != null && label.length() > 0) {
                    mark = label;
                } else if (shown.length() > 0 && !isNumber(shown)) {
                    mark = shown;
                }
            } else if ("note-body".equals(x.name)) {
                // a note's paragraph naming a master page starts no page: LibreOffice ignores it
                int savedNotes = noteDepth;
                noteDepth++;
                content(x, body, null);
                noteDepth = savedNotes;
            } else {
                x.skipElement();
            }
        }
        p.text.append(new Note("n" + ++noteCounter, kind, mark, body),
                style(props, p.link, p.revision));
        p.space = false;
    }

    // text:notes-configuration of the styles part, null when it has none
    private NoteNumbering odtFootnotes;
    private NoteNumbering odtEndnotes;

    /// Reads a `text:notes-configuration`; its start value counts from 0.
    static NoteNumbering notesConfiguration(XmlScanner x, boolean endnote) {
        NoteNumbering n = endnote ? NoteNumbering.ENDNOTES : NoteNumbering.FOOTNOTES;
        String nf = x.attr("num-format");
        int format = NoteNumbering.FORMAT_DECIMAL;
        if ("i".equals(nf)) {
            format = NoteNumbering.FORMAT_LOWER_ROMAN;
        } else if ("I".equals(nf)) {
            format = NoteNumbering.FORMAT_UPPER_ROMAN;
        } else if ("a".equals(nf)) {
            format = NoteNumbering.FORMAT_LOWER_LETTER;
        } else if ("A".equals(nf)) {
            format = NoteNumbering.FORMAT_UPPER_LETTER;
        }
        n = n.withFormat(format).withStart(x.intAttr("start-value", 0) + 1);
        String at = x.attr("start-numbering-at");
        n = n.withRestart("page".equals(at) ? NoteNumbering.RESTART_PAGE
                : "chapter".equals(at) ? NoteNumbering.RESTART_SECTION : NoteNumbering.RESTART_CONTINUOUS);
        return n;
    }

    private static boolean isNumber(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return s.length() > 0;
    }

    /// Comment ids by annotation name, for replies that name their parent.
    private final Map<String, String> namedComments = new HashMap<String, String>();

    private void annotation(XmlScanner x, Para p) throws IOException {
        String name = x.attr("name");
        String parentName = x.attr("parent-name");
        String resolved = x.attr("resolved");
        String author = null;
        String date = null;
        StringBuilder text = new StringBuilder();
        // the body's paragraphs and lists as read, written back while the text is unedited
        StringBuilder body = new StringBuilder();
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("creator".equals(x.name)) {
                author = x.elementText().trim();
            } else if ("date".equals(x.name)) {
                date = x.elementText().trim();
            } else if ("p".equals(x.name) || "h".equals(x.name)) {
                String raw = x.rawElement();
                body.append(raw);
                XmlScanner px = new XmlScanner(new ByteArrayInputStream(StringUtil.getBytes(raw)),
                        budget);
                px.next();
                if (text.length() > 0) {
                    text.append('\n');
                }
                text.append(px.elementText());
            } else if ("list".equals(x.name) || "sender-initials".equals(x.name)
                    || "creator-initials".equals(x.name)) {
                // initials come before the paragraphs, as the body is written after the date
                body.append(x.rawElement());
            } else {
                x.skipElement();
            }
        }
        int at = p.text.length();
        String parent = parentName == null ? null : namedComments.get(parentName);
        Comment c = new Comment("c" + ++commentCounter, author, date, text.toString(),
                "true".equals(resolved), p.id, at, p.id, at, parent);
        if (name != null) {
            namedComments.put(name, c.id);
        }
        if (body.length() > 0) {
            if (frames == null) {
                frames = new OdfFrames(parts);
            }
            OdfFrames.Kept k = frames.keep(body.toString());
            if (k != null) {
                commentBodies.put(c.id, new Object[] {c.text, k});
            }
        }
        comments.add(c);
        if (regionComments != null) {
            regionComments.add(c.id);
        }
        if (name != null) {
            openComments.put(name, c);
        }
    }

    private int commentIndex(String id) {
        for (int i = comments.size() - 1; i >= 0; i--) {
            if (comments.get(i).id.equals(id)) {
                return i;
            }
        }
        return -1;
    }

    private Picture shapeOf(StringBuilder text, String geometry, boolean custom, Style gs,
            float w, float h, float y, String anchorType, String extra) {
        if (Float.isNaN(w) || Float.isNaN(h) || w <= 0 || h <= 0 || w > 20000 || h > 20000) {
            return null;
        }
        DrawingShape base = custom ? DrawingShape.of(geometry) : DrawingShape.textBox("");
        DrawingShape s = base.withText(text == null ? "" : text.toString());
        if (gs != null) {
            s = new DrawingShape(geometry, gs.shapeFill == -2 ? base.fill : gs.shapeFill,
                    gs.shapeLine == -2 ? base.line : gs.shapeLine, gs.shapeLineWidth, s.text,
                    gs.shapeTextColor == -2 ? base.textColor : gs.shapeTextColor, -1,
                    gs.shapeTextSize, gs.shapeBold, gs.shapeAnchor == null ? base.anchor
                    : gs.shapeAnchor, gs.shapeShadow, !custom);
            s = gs.shapeVertical == 2 ? s.withUpwardText() : gs.shapeVertical == 1 ? s.withVerticalText(true) : s;
        }
        Picture pic = Picture.shape(ids.next('i'), s.withExtra(extra), w, h);
        boolean floats = "paragraph".equals(anchorType) || "char".equals(anchorType);
        if (floats && gs != null && gs.wrap != null) {
            return pic.withWrap(gs.wrap, gs.horizontal, y, gs.distance < 0 ? 9 : gs.distance);
        }
        return floats ? pic.withWrap(Picture.IN_FRONT, Picture.LEFT, y, 9)
                : pic.withWrap(Picture.INLINE, Picture.LEFT, 0, 0);
    }

    /// SmartArt, a chart or ink written as a draw:g: its first shape is the editable one, the
    /// rest only draw it for other applications.
    private Picture graphicGroup(XmlScanner x) throws IOException {
        Picture pic = null;
        int depth = 1;
        while (depth > 0) {
            int e = x.next();
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e == XmlScanner.END) {
                depth--;
            } else if (e == XmlScanner.START) {
                if (pic == null && ("custom-shape".equals(x.name) || "frame".equals(x.name))) {
                    pic = frame(x, "custom-shape".equals(x.name));
                } else {
                    x.skipElement();
                }
            }
        }
        return pic;
    }

    /// A drawing inside a link (`draw:a` around a frame or a shape): the model reads the
    /// drawing it holds, and the markup kept for an unedited save is the whole link, so the
    /// drawing still leads where it did. An edited drawing is written from the model, without
    /// the link. Null when nothing can be kept.
    private Picture linkedDrawing(XmlScanner x) throws IOException {
        String raw = x.rawElement();
        int gt = raw.indexOf('>');
        if (gt < 0 || raw.charAt(gt - 1) == '/') {
            return null;
        }
        String inner = raw.substring(gt + 1);
        XmlScanner fx = new XmlScanner(new ByteArrayInputStream(StringUtil.getBytes(raw)), budget);
        fx.next();
        int e = fx.next();
        while (e != XmlScanner.START && e != XmlScanner.EOF && e != XmlScanner.END) {
            e = fx.next();
        }
        Picture pic = null;
        if (e == XmlScanner.START && ("frame".equals(fx.name) || "custom-shape".equals(fx.name))) {
            frameEquation = null;
            pic = frame(fx, "custom-shape".equals(fx.name));
            if (frameEquation != null) {
                pic = null;
                frameEquation = null;
            }
        }
        if (frames == null) {
            frames = new OdfFrames(parts);
        }
        OdfFrames.Kept k = frames.keep(raw);
        if (pic == null) {
            return placeholder(inner, k);
        }
        pic.odfKept = k;
        return pic;
    }

    /// A frame read once as markup and its model parsed from that markup, so an unedited frame
    /// goes back verbatim; frames nested in it are never captured again.
    private Picture keptFrame(XmlScanner x, String n) throws IOException {
        String raw = x.rawElement();
        XmlScanner fx = new XmlScanner(new ByteArrayInputStream(StringUtil.getBytes(raw)), budget);
        fx.next();
        Picture pic = frame(fx, "custom-shape".equals(n));
        if (frameEquation != null) {
            return pic;
        }
        if (frames == null) {
            frames = new OdfFrames(parts);
        }
        OdfFrames.Kept k = frames.keep(raw);
        if (pic == null) {
            return placeholder(raw, k);
        }
        pic.odfKept = k;
        return pic;
    }

    /// A drawing the model has no form for (a shape, a frame whose picture is missing from
    /// the package), held only as its kept markup: a linked picture naming what it points at,
    /// which shows its alternative text and is written back as it was read. Null when the
    /// markup cannot be kept.
    private Picture placeholder(String raw, OdfFrames.Kept k) {
        if (k == null) {
            return null;
        }
        int gt = raw.indexOf('>');
        String head = gt < 0 ? raw : raw.substring(0, gt);
        float w = length(OdfFrames.attr(head, "svg:width"), 0);
        float h = length(OdfFrames.attr(head, "svg:height"), 0);
        String href = OdfFrames.attr(raw, "xlink:href");
        String name = OdfFrames.attr(head, "draw:name");
        // the frame's own description, as written for a linked picture, before its name
        int ds = raw.indexOf("<svg:desc>");
        int de = ds < 0 ? -1 : raw.indexOf("</svg:desc>", ds);
        if (de > ds && raw.indexOf('<', ds + 10) == de) {
            name = DocxReader.unescape(raw.substring(ds + 10, de));
        }
        Picture pic = Picture.linked(ids.next('i'), href != null && href.length() > 0 ? href
                : "drawing", w > 0 && w < 20000 ? w : 72, h > 0 && h < 20000 ? h : 72,
                name == null ? "" : name);
        pic.odfKept = k;
        return pic;
    }

    /// Whether `n` names a draw shape the model has no form for.
    private static boolean otherShape(String n) {
        return "rect".equals(n) || "ellipse".equals(n) || "line".equals(n) || "polygon".equals(n)
                || "polyline".equals(n) || "path".equals(n) || "connector".equals(n)
                || "measure".equals(n) || "caption".equals(n) || "regular-polygon".equals(n)
                || "circle".equals(n) || "g".equals(n) || "control".equals(n)
                || "scene".equals(n);
    }

    /// The linear text of the equation the last frame held, or null.
    private String frameEquation;

    private boolean frameDisplay;

    // a frame name a draw:chain-next-name pointed at: the chain it continues and its place
    private final Map<String, Object[]> chainOf = new HashMap<String, Object[]>();

    private Picture frame(XmlScanner x, boolean custom) throws IOException {
        List<Block> boxBlocks = null;
        StringBuilder customText = null;
        Object[] chain = null;
        StringBuilder text = null;
        int paragraphs = 0;
        String geometry = "rect";
        float w = length(x.attr("width"), 0);
        float h = length(x.attr("height"), 0);
        String alt = x.attr("name");
        String extra = x.attr("cn1drawing");
        String anchor = x.attr("anchor-type");
        Style gs = styles.get(x.attr("style-name"));
        float y = length(x.attr("y"), 0);
        float fx = x.attr("x") == null ? Float.NaN : length(x.attr("x"), Float.NaN);
        String href = null;
        String desc = null;
        int depth = 1;
        while (depth > 0) {
            int e = x.next();
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e == XmlScanner.END) {
                depth--;
                continue;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("image".equals(x.name) && href == null) {
                href = x.attr("href");
                depth++;
            } else if ("text-box".equals(x.name)) {
                text = new StringBuilder();
                // a frame that grows with its text gives its height only as a minimum
                if (h <= 0) {
                    h = length(x.attr("min-height"), 0);
                }
                if (w <= 0) {
                    w = length(x.attr("min-width"), 0);
                }
                String next = x.attr("chain-next-name");
                // the box's paragraphs, lists and tables, read like the body's
                boxBlocks = new ArrayList<Block>();
                content(x, boxBlocks, null);
                for (int i = 0; i < boxBlocks.size(); i++) {
                    if (i > 0) {
                        text.append('\n');
                    }
                    Document.appendPlainText(text, boxBlocks.get(i));
                }
                chain = alt == null ? null : chainOf.get(alt);
                if (chain == null && next != null && alt != null) {
                    chain = new Object[] {alt, Integer.valueOf(0)};
                }
                if (chain != null && next != null) {
                    int place = ((Integer) chain[1]).intValue() + 1;
                    chainOf.put(next, new Object[] {chain[0], Integer.valueOf(place)});
                }
            } else if (custom && text == null && ("p".equals(x.name) || "h".equals(x.name))) {
                // a custom shape's own paragraphs, read with their formatting
                if (boxBlocks == null) {
                    boxBlocks = new ArrayList<Block>();
                }
                paragraph(x, boxBlocks, "h".equals(x.name), null);
                customText = new StringBuilder();
                for (int i = 0; i < boxBlocks.size(); i++) {
                    if (i > 0) {
                        customText.append('\n');
                    }
                    Document.appendPlainText(customText, boxBlocks.get(i));
                }
            } else if ("p".equals(x.name) && (custom || text != null)) {
                if (text == null) {
                    text = new StringBuilder();
                }
                if (paragraphs > 0) {
                    text.append('\n');
                }
                paragraphs++;
                text.append(x.elementText());
            } else if ("enhanced-geometry".equals(x.name)) {
                String t = x.attr("type");
                geometry = t == null ? "rect" : OdtWriter.odfType(t, false);
                depth++;
            } else if ("math".equals(x.name)) {
                frameDisplay = "block".equals(x.attr("display"));
                depth++;
            } else if ("annotation".equals(x.name)) {
                String enc = x.attr("encoding");
                String t = x.elementText();
                if ("UnicodeMath".equals(enc) || frameEquation == null) {
                    frameEquation = t;
                }
            } else if ("desc".equals(x.name) || "title".equals(x.name)) {
                String t = x.elementText().trim();
                if (t.length() > 0 && desc == null) {
                    desc = t;
                }
            } else {
                depth++;
            }
        }
        if (customText != null) {
            text = customText;
        }
        if (href == null && (custom || text != null)) {
            Picture shape = shapeOf(text, geometry, custom, gs, w, h, y, anchor, extra);
            if (shape != null && (boxBlocks != null && !boxBlocks.isEmpty() || chain != null)) {
                DrawingShape ds = boxBlocks != null && !boxBlocks.isEmpty()
                        ? shape.shape.withContent(boxBlocks) : shape.shape;
                if (chain != null) {
                    ds = ds.withChain((String) chain[0], ((Integer) chain[1]).intValue());
                }
                shape = shape.withShape(ds);
            }
            if (shape != null && shape.isFloating()) {
                shape = shape.withOffsetX(fx);
            }
            return shape == null || desc == null ? shape : shape.withDescription(desc);
        }
        if (href == null) {
            return null;
        }
        byte[] data = parts.get(ZipParts.resolve("", href));
        if (data == null || data.length == 0) {
            return null;
        }
        if (Float.isNaN(w) || Float.isNaN(h) || w <= 0 || h <= 0 || w > 20000 || h > 20000) {
            w = 100;
            h = 100;
        }
        Picture pic = new Picture(ids.next('i'), data, null, w, h, desc != null ? desc : alt);
        boolean floats = "paragraph".equals(anchor) || "char".equals(anchor);
        if (floats && gs != null && gs.wrap != null) {
            pic = pic.withWrap(gs.wrap, gs.horizontal, y, gs.distance < 0 ? 9 : gs.distance);
        } else if (floats) {
            pic = pic.withWrap(Picture.SQUARE, Picture.LEFT, y, 9);
        }
        if (floats) {
            pic = pic.withOffsetX(fx);
        }
        if (gs != null && gs.pictureFormat != null) {
            pic = pic.withFormat(PictureFormatXml.odtCrop(gs.pictureFormat, gs.clip, w, h));
        }
        return pic;
    }

    // ------------------------------------------------------------------ tables

    /// Tables nested deeper than this are refused: Word stops well short of it, and each
    /// level costs stack frames a hostile file could otherwise exhaust.
    private static final int MAX_TABLE_DEPTH = 16;
    private int tableDepth;

    private Table table(XmlScanner x) throws IOException {
        if (tableDepth >= MAX_TABLE_DEPTH) {
            throw new IOException("Tables are nested too deeply");
        }
        tableDepth++;
        try {
            return readTable(x);
        } finally {
            tableDepth--;
        }
    }

    /// The paper color, page border and page numbering of a `style:page-layout-properties`.
    private static PageSpec pageExtras(XmlScanner x, PageSpec spec) {
        PageSpec out = spec;
        String mode = x.attr("layout-grid-mode");
        if ("line".equals(mode) || "both".equals(mode)) {
            float base = length(x.attr("layout-grid-base-width"), 0);
            out = out.withGrid(x.intAttr("layout-grid-lines", 0), "both".equals(mode) && base > 0.5f
                    ? Math.round(out.contentWidth() / base) : 0);
        }
        int flags = ("true".equals(x.attr("hyphenate")) ? PageSpec.HYPHENATE : 0)
                | ("true".equals(x.attr("compress-punctuation")) ? PageSpec.COMPRESS_PUNCTUATION : 0)
                | (x.attr("writing-mode") != null && x.attr("writing-mode").startsWith("rl") ? PageSpec.RTL : 0);
        if (flags != 0) {
            out = out.withTextFlags(flags);
        }
        String bg = x.attr("background-color");
        if (bg != null && bg.length() == 7 && bg.charAt(0) == '#') {
            out = out.withPageColor(Rgb.parse6(bg.substring(1), -1));
        }
        String border = x.attr("border");
        if (border != null) {
            String b = border.trim();
            int hash = b.indexOf('#');
            int sp = b.indexOf(' ');
            if (!"none".equals(b) && sp > 0) {
                int color = hash >= 0 && hash + 7 <= b.length() ? Rgb.parse6(b.substring(hash + 1, hash + 7), 0) : 0;
                out = out.withBorder(length(b.substring(0, sp), 0), color);
            }
        }
        String nf = x.attr("num-format");
        int format = PageSpec.NUMBER_DECIMAL;
        if ("i".equals(nf)) {
            format = PageSpec.NUMBER_LOWER_ROMAN;
        } else if ("I".equals(nf)) {
            format = PageSpec.NUMBER_UPPER_ROMAN;
        } else if ("a".equals(nf)) {
            format = PageSpec.NUMBER_LOWER_LETTER;
        } else if ("A".equals(nf)) {
            format = PageSpec.NUMBER_UPPER_LETTER;
        }
        String va = x.attr("vertical-align");
        if ("middle".equals(va) || "center".equals(va)) {
            out = out.withVerticalAlign(PageSpec.VALIGN_CENTER);
        } else if ("bottom".equals(va)) {
            out = out.withVerticalAlign(PageSpec.VALIGN_BOTTOM);
        }
        return out.withNumbering(format, x.intAttr("first-page-number", 1));
    }

    /// A cell's shading, border, padding and vertical alignment from `style:table-cell-properties`.
    private static Table.CellFormat cellProperties(XmlScanner x) {
        Table.CellFormat f = Table.CellFormat.DEFAULT;
        String bg = x.attr("background-color");
        if (bg != null && bg.length() == 7 && bg.charAt(0) == '#') {
            f = f.withShading(Rgb.parse6(bg.substring(1), -1));
        }
        String border = x.attr("border");
        if (border == null) {
            border = x.attr("border-top");
        }
        if (border != null) {
            String b = border.trim();
            if ("none".equals(b) || b.startsWith("0pt") || b.startsWith("0 ") || "0".equals(b)) {
                f = f.withBorder(0, 0);
            } else {
                int hash = b.indexOf('#');
                int sp = b.indexOf(' ');
                int color = hash >= 0 && hash + 7 <= b.length() ? Rgb.parse6(b.substring(hash + 1, hash + 7), 0) : 0;
                f = f.withBorder(Math.max(0.25f, length(sp > 0 ? b.substring(0, sp) : b, 0.5f)), color);
            }
        }
        String pad = x.attr("padding");
        if (pad == null) {
            pad = x.attr("padding-top");
        }
        if (pad != null) {
            f = f.withMargin(length(pad, -1));
        }
        String wm = x.attr("writing-mode");
        if ("tb-rl".equals(wm) || "tb".equals(wm)) {
            f = f.withTextDirection(Table.CellFormat.TOP_TO_BOTTOM);
        } else if ("bt-lr".equals(wm)) {
            f = f.withTextDirection(Table.CellFormat.BOTTOM_TO_TOP);
        } else if (wm != null && wm.length() > 0) {
            f = f.withWritingMode(wm);
        }
        String va = x.attr("vertical-align");
        if ("middle".equals(va)) {
            f = f.withVerticalAlign(Table.CellFormat.CENTER);
        } else if ("bottom".equals(va)) {
            f = f.withVerticalAlign(Table.CellFormat.BOTTOM);
        }
        return f;
    }

    private static int odfLook(XmlScanner x) {
        int look = Table.LOOK_DEFAULT;
        look = odfFlag(x, "use-first-row-styles", look, Table.LOOK_FIRST_ROW, false);
        look = odfFlag(x, "use-last-row-styles", look, Table.LOOK_LAST_ROW, false);
        look = odfFlag(x, "use-first-column-styles", look, Table.LOOK_FIRST_COLUMN, false);
        look = odfFlag(x, "use-last-column-styles", look, Table.LOOK_LAST_COLUMN, false);
        look = odfFlag(x, "use-banding-rows-styles", look, Table.LOOK_NO_ROW_BANDS, true);
        return odfFlag(x, "use-banding-columns-styles", look, Table.LOOK_NO_COLUMN_BANDS, true);
    }

    private static int odfFlag(XmlScanner x, String name, int look, int flag, boolean inverted) {
        String v = x.attr(name);
        if (v == null) {
            return look;
        }
        boolean on = "true".equals(v) != inverted;
        return on ? look | flag : look & ~flag;
    }

    private Table readTable(XmlScanner x) throws IOException {
        String id = ids.next('t');
        Style tableStyle = styles.get(x.attr("style-name"));
        List<String> columnRaw = new ArrayList<String>();
        boolean anyColumnRaw = false;
        boolean columnGroup = false;
        int groupDepth = 0;
        String template = x.attr("template-name");
        String styleColors = x.attr("cn1-style-colors");
        boolean rtl = "true".equals(x.attr("cn1-rtl"));
        int look = odfLook(x);
        String caption = null;
        String description = null;
        List<List<Table.CellFormat>> formats = new ArrayList<List<Table.CellFormat>>();
        List<Float> heights = new ArrayList<Float>();
        List<List<List<Block>>> rows = new ArrayList<List<List<Block>>>();
        List<int[]> anchors = new ArrayList<int[]>();
        List<String> outerRowRaw = tableRowRaw;
        List<String> ownRowRaw = new ArrayList<String>();
        tableRowRaw = ownRowRaw;
        int headerRows = 0;
        List<Float> grid = new ArrayList<Float>();
        for (int e = x.next(); e != XmlScanner.END || groupDepth > 0; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e == XmlScanner.END) {
                // the end of a column group, whose columns were read in place
                groupDepth--;
                continue;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if (("table-columns".equals(n) || "table-header-columns".equals(n)
                    || "table-column-group".equals(n)) && groupDepth < 4) {
                columnGroup |= "table-columns".equals(n);
                groupDepth++;
            } else if ("table-column".equals(n)) {
                Style st = styles.get(x.attr("style-name"));
                int repeat = Math.max(1, Math.min(MAX_COLUMNS, x.intAttr("number-columns-repeated", 1)));
                for (int i = 0; i < repeat && grid.size() < MAX_COLUMNS; i++) {
                    grid.add(Float.valueOf(st == null ? 0 : st.columnWidth));
                    columnRaw.add(st == null ? null : st.columnRaw);
                    anyColumnRaw |= st != null && st.columnRaw != null;
                }
                x.skipElement();
            } else if ("table-header-rows".equals(n)) {
                int before = rows.size();
                rows(x, rows, anchors, formats, heights);
                headerRows = before == 0 ? rows.size() : headerRows;
            } else if ("table-rows".equals(n) || "table-row-group".equals(n)) {
                rows(x, rows, anchors, formats, heights);
            } else if ("table-row".equals(n)) {
                row(x, rows, anchors, formats, heights);
            } else if ("title".equals(n)) {
                caption = x.elementText();
            } else if ("desc".equals(n)) {
                description = x.elementText();
            } else {
                x.skipElement();
            }
        }
        if (rows.isEmpty()) {
            return null;
        }
        int columns = 0;
        for (List<List<Block>> r : rows) {
            columns = Math.max(columns, r.size());
        }
        for (List<List<Block>> r : rows) {
            while (r.size() < columns) {
                r.add(new ArrayList<Block>());
            }
        }
        List<Table.Merge> merges = new ArrayList<Table.Merge>();
        if ((long) rows.size() * columns > MAX_CELLS) {
            // ragged rows: one wide row over many narrow ones still makes a full grid here
            throw new IOException("The table is too large");
        }
        boolean[][] used = new boolean[rows.size()][columns];
        for (int[] a : anchors) {
            int r = a[0];
            int c = a[1];
            int h = Math.min(a[2], rows.size() - r);
            int w = Math.min(a[3], columns - c);
            boolean free = true;
            for (int rr = r; rr < r + h && free; rr++) {
                for (int cc = c; cc < c + w; cc++) {
                    if (used[rr][cc]) {
                        free = false;
                        break;
                    }
                }
            }
            if (!free || h * w <= 1) {
                continue;
            }
            for (int rr = r; rr < r + h; rr++) {
                for (int cc = c; cc < c + w; cc++) {
                    used[rr][cc] = true;
                }
            }
            merges.add(new Table.Merge(r, c, h, w));
        }
        Table t = DocxReader.withGrid(new Table(id, rows, merges, Math.min(headerRows, rows.size()))
                .withFormatting(formats, heights).withStyle(template).withLook(look)
                .withAltText(caption, description).withStored(styleColors, rtl), grid);
        String props = tableStyle == null ? null : tableStyle.tableRaw;
        if (columnGroup) {
            t = t.withOdtColumnGroup(true);
        }
        tableRowRaw = outerRowRaw;
        if (anyRowRaw(ownRowRaw) && ownRowRaw.size() == t.rows()) {
            t = t.withOdtRowMarkup(ownRowRaw);
        }
        if (props != null || anyColumnRaw) {
            // a file may declare more columns than any row fills; the model keeps the ones
            // the cells use, and each keeps its own column style
            t = t.withOdtMarkup(props, anyColumnRaw && columns > 0 && columnRaw.size() >= columns
                    ? columnRaw.subList(0, columns).toArray(new String[columns]) : null);
        }
        return t;
    }

    /// Prefixes the OpenDocument writer declares, so kept markup in them is well formed there.
    private static final String[] WRITER_PREFIXES = {"style", "fo", "table", "text", "draw",
        "svg", "xlink", "loext", "office", "dc", "meta", "config", "number"};

    /// `raw` as markup an OpenDocument writer can put back: null when it names a prefix the
    /// writer does not declare, and without its children when they point into the package
    /// (a background picture the writer does not carry).
    static String keptRaw(String raw) {
        return keptRaw(raw, false);
    }

    /// The children of kept markup `raw` (see `keptRaw`), "" when it has none or is null.
    static String childrenOf(String raw) {
        if (raw == null) {
            return "";
        }
        int gt = raw.indexOf('>');
        int close = raw.lastIndexOf("</");
        if (gt < 1 || raw.charAt(gt - 1) == '/' || close <= gt) {
            return "";
        }
        return raw.substring(gt + 1, close);
    }

    /// Whether every `xlink:href` of `raw` names a picture inside the package, which the
    /// package passthrough carries with the markup that names it.
    static boolean onlyPackagePictures(String raw) {
        String marker = "xlink:href=\"";
        for (int i = raw.indexOf(marker); i >= 0; i = raw.indexOf(marker, i + 1)) {
            int q = i + marker.length();
            if (!raw.startsWith("Pictures/", q) && !raw.startsWith("./Pictures/", q)) {
                return false;
            }
        }
        return true;
    }

    /// `keptRaw`, keeping children that name only pictures inside the package when `pictures`.
    static String keptRaw(String raw, boolean pictures) {
        if (raw == null) {
            return null;
        }
        String r = raw;
        if (r.indexOf("xlink:href") >= 0 && !(pictures && onlyPackagePictures(r))) {
            int gt = r.indexOf('>');
            if (gt < 0) {
                return null;
            }
            r = r.charAt(gt - 1) == '/' ? r.substring(0, gt + 1) : r.substring(0, gt) + "/>";
            if (r.indexOf("xlink:href") >= 0) {
                return null;
            }
        }
        int i = 0;
        int n = r.length();
        while (i < n) {
            int colon = r.indexOf(':', i);
            if (colon < 0) {
                break;
            }
            int start = colon;
            while (start > 0 && isNameChar(r.charAt(start - 1))) {
                start--;
            }
            char before = start > 0 ? r.charAt(start - 1) : ' ';
            if (before == '<' || before == '/' || before == ' ') {
                String prefix = r.substring(start, colon);
                boolean ok = false;
                for (String w : WRITER_PREFIXES) {
                    ok |= w.equals(prefix);
                }
                if (!ok && prefix.length() > 0) {
                    return null;
                }
            }
            int quote = r.indexOf('"', colon);
            int space = r.indexOf(' ', colon);
            i = colon + 1;
            if (quote >= 0 && (space < 0 || quote < space) && r.charAt(quote - 1) == '=') {
                // skip the attribute's value, which may hold a colon of its own
                int close = r.indexOf('"', quote + 1);
                i = close < 0 ? n : close + 1;
            }
        }
        return r;
    }

    private static boolean isNameChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-'
                || c == '_' || c == '.';
    }

    private void rows(XmlScanner x, List<List<List<Block>>> rows, List<int[]> anchors,
            List<List<Table.CellFormat>> formats, List<Float> heights) throws IOException {
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e == XmlScanner.START) {
                if ("table-row".equals(x.name)) {
                    row(x, rows, anchors, formats, heights);
                } else {
                    x.skipElement();
                }
            }
        }
    }

    private void row(XmlScanner x, List<List<List<Block>>> rows, List<int[]> anchors,
            List<List<Table.CellFormat>> formats, List<Float> heights) throws IOException {
        int repeat = Math.max(1, Math.min(100, x.intAttr("number-rows-repeated", 1)));
        Style rowStyle = styles.get(x.attr("style-name"));
        float height = rowStyle == null ? 0 : rowStyle.rowHeight;
        List<Table.CellFormat> rowFormats = new ArrayList<Table.CellFormat>();
        List<List<Block>> row = new ArrayList<List<Block>>();
        int r = rows.size();
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The OpenDocument file is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            boolean covered = "covered-table-cell".equals(x.name);
            if (!"table-cell".equals(x.name) && !covered) {
                x.skipElement();
                continue;
            }
            int cols = Math.max(1, Math.min(MAX_COLUMNS, x.intAttr("number-columns-repeated", 1)));
            int spanC = Math.max(1, Math.min(MAX_COLUMNS, x.intAttr("number-columns-spanned", 1)));
            int spanR = Math.max(1, Math.min(MAX_ROWS, x.intAttr("number-rows-spanned", 1)));
            Style cellStyle = styles.get(x.attr("style-name"));
            Table.CellFormat format = cellStyle == null || cellStyle.cell == null ? Table.CellFormat.DEFAULT
                    : cellStyle.cell;
            if (cellStyle != null && cellStyle.dataStyle != null && dataStyles.containsKey(cellStyle.dataStyle)) {
                format = format.withOdfDataStyle(cellStyle.dataStyle, dataStyles.get(cellStyle.dataStyle));
            }
            List<Block> cell = new ArrayList<Block>();
            content(x, cell, null);
            for (int k = 0; k < cols && row.size() < MAX_COLUMNS; k++) {
                rowFormats.add(format);
                if (!covered && (spanC > 1 || spanR > 1)) {
                    anchors.add(new int[] {r, row.size(), spanR, spanC});
                }
                row.add(k == 0 ? cell : new ArrayList<Block>(cell));
            }
        }
        if (row.isEmpty()) {
            return;
        }
        for (int i = 0; i < repeat && rows.size() < MAX_ROWS; i++) {
            cells += row.size();
            if (cells > MAX_CELLS) {
                throw new IOException("The tables have too many cells");
            }
            List<List<Block>> copy = i == 0 ? row : new ArrayList<List<Block>>(row);
            rows.add(copy);
            formats.add(rowFormats);
            heights.add(Float.valueOf(height));
            if (tableRowRaw != null) {
                tableRowRaw.add(rowStyle == null || rowStyle.rowRaw == null ? ""
                        : OdtWriter.pt(height > 0 ? Math.min(height, 1584) : 0) + "\n"
                        + rowStyle.rowRaw);
            }
        }
    }

    private static boolean anyRowRaw(List<String> raw) {
        for (String s : raw) {
            if (s.length() > 0) {
                return true;
            }
        }
        return false;
    }
}
