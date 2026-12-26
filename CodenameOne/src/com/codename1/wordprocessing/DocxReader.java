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

import com.codename1.presentation.ChartSpec;
import com.codename1.presentation.ChartXml;
import com.codename1.impl.office.ZipParts;
import com.codename1.impl.xml.XmlScanner;
import com.codename1.util.StringUtil;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Reads Office Open XML word processing documents (`.docx`, `.docm`, `.dotx`).
///
/// What the model holds is read: paragraphs with their style, alignment, spacing, indent and
/// list membership; runs with fonts, sizes, colors, highlight, emphasis, links and tracked
/// changes; fields (the cached result is kept); footnotes and endnotes; review comments;
/// tables with merged cells; inline and anchored pictures; the page size and margins of the
/// last section. Everything else -- headers, footers, text boxes, charts, equations -- is
/// skipped.
final class DocxReader {
    /// Word's own grid stops at 63 columns, but a table another application wrote (an
    /// OpenDocument table of 94 columns saved as Word) can be wider; past this is damage.
    private static final int MAX_COLUMNS = 1024;

    private static final int MAX_ROWS = 32767;

    private static final String REL_OFFICE = "/officeDocument";

    private final Map<String, byte[]> parts;
    private final long[] budget = {XmlScanner.MAX_DOCUMENT};
    private final Ids ids = new Ids();
    private String main = "word/document.xml";
    private final Map<String, String[]> rels = new HashMap<String, String[]>();
    private final Map<String, Style> styles = new java.util.LinkedHashMap<String, Style>();
    // the id each bookmark had in the file, by name, the first one only
    private final Map<String, Integer> bookmarkIds = new HashMap<String, Integer>();

    private void bookmarkId(String name, String id) {
        if (id == null || id.length() == 0 || id.length() > 9 || bookmarkIds.containsKey(name)) {
            return;
        }
        int v = 0;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (c < '0' || c > '9') {
                return;
            }
            v = v * 10 + c - '0';
        }
        bookmarkIds.put(name, Integer.valueOf(v));
    }
    private final Props defaults = new Props();

    // the docDefaults element of the styles part as the source wrote it, or null
    private String docDefaults;
    // the w:lang of the docDefaults run properties, the document's default language, or null
    private String docDefaultLanguage;
    // widow control as the docDefaults paragraph properties set it: a styles part whose
    // defaults omit it leaves every paragraph without it (ECMA-376 17.3.1.44), so
    // FALSE there; null when the package has no docDefaults at all
    private Boolean defaultWidow;
    private String defaultParagraphStyle;
    private final Map<String, String[]> abstractFormats = new HashMap<String, String[]>();
    private final Map<String, int[]> abstractStarts = new HashMap<String, int[]>();
    private final Map<String, String[]> abstractTexts = new HashMap<String, String[]>();
    private final Map<String, String> numToAbstract = new HashMap<String, String>();
    private final Map<String, int[]> numOverrides = new HashMap<String, int[]>();
    private final Set<String> seenAbstracts = new HashSet<String>();
    private final Set<String> seenNums = new HashSet<String>();
    private final Map<String, List<Block>> footnotes = new HashMap<String, List<Block>>();
    private final Map<String, List<Block>> endnotes = new HashMap<String, List<Block>>();
    private final Map<String, String[]> commentData = new HashMap<String, String[]>();
    private final Map<String, String[]> commentStarts = new HashMap<String, String[]>();
    // the tracked insertion around each comment's reference run, by comment id
    private final Map<String, Revision> commentRevisions = new HashMap<String, Revision>();
    private final Map<String, String[]> commentEnds = new HashMap<String, String[]>();
    private final List<String> commentOrder = new ArrayList<String>();
    private String majorFont = "Calibri Light";
    private String minorFont = "Calibri";
    private PageSpec page;
    private int noteCounter;
    /// Every section's page and start, in order; the body's last one closes the list.
    private final List<PageSpec> sectionPages = new ArrayList<PageSpec>();
    private final List<Boolean> sectionNewPage = new ArrayList<Boolean>();
    /// Per section: the six header and footer parts it names (header default, first, even,
    /// footer default, first, even), or null when it names none and is linked.
    private final List<String[]> sectionParts = new ArrayList<String[]>();
    private final List<Boolean> sectionTitle = new ArrayList<Boolean>();
    private boolean evenAndOdd;

    // whether a kept w:formProt protects: present and not w:val="0"/"false"/"off"
    static boolean formProtected(String xml) {
        if (xml == null) {
            return false;
        }
        return xml.indexOf("w:val=\"0\"") < 0 && xml.indexOf("w:val=\"false\"") < 0
                && xml.indexOf("w:val=\"off\"") < 0;
    }
    private boolean evenAndOddOff;

    /// The `PageSpec` text flags the settings part turns on.
    private int textFlags;
    private String watermark;
    private boolean skipPict;
    private int background = -1;
    private boolean sectionPending;

    private DocxReader(Map<String, byte[]> parts) {
        this.parts = parts;
    }

    static Document read(InputStream in) throws IOException {
        return new DocxReader(ZipParts.read(in, "Word document")).read();
    }

    /// Reads a package already in memory, as the parts the `.doc` translation produces.
    static Document read(Map<String, byte[]> parts) throws IOException {
        return new DocxReader(parts).read();
    }

    /// Per-property formatting, every field optional, so style layers can be overlaid.
    static final class Props {
        String font;
        String fontTheme;
        Float size;
        Integer color;
        Integer background;
        String themeColor;
        String themeFill;
        String highlight;
        Boolean bold;
        Boolean italic;
        Boolean underline;
        Boolean strike;
        Boolean hidden;
        String script;
        int effectsOn;
        int effectsOff;
        Float spacing;
        Float position;
        Float positionPercent;
        Integer scale;
        String ruby;
        /// The `style:ruby-properties` of an OpenDocument ruby's style, as read, or null.
        String rubyOdf;
        /// Run properties the model does not hold, as markup; never inherited from a style.
        String markup;
        String charStyle;
        Integer enclose;
        /// The language of the text as a BCP 47 tag; inherited like the other properties.
        String language;
        /// The run's tracked formatting change (`w:rPrChange`) as markup; never inherited.
        String change;

        void effect(int bit, boolean on) {
            if (on) {
                effectsOn |= bit;
                effectsOff &= ~bit;
            } else {
                effectsOff |= bit;
                effectsOn &= ~bit;
            }
        }

        void overlay(Props p) {
            if (p == null) {
                return;
            }
            if (p.font != null || p.fontTheme != null) {
                font = p.font;
                fontTheme = p.fontTheme;
            }
            size = p.size != null ? p.size : size;
            if (p.color != null) {
                color = p.color;
                themeColor = p.themeColor;
            }
            if (p.background != null) {
                background = p.background;
                themeFill = p.themeFill;
                highlight = p.highlight;
            }
            bold = p.bold != null ? p.bold : bold;
            italic = p.italic != null ? p.italic : italic;
            underline = p.underline != null ? p.underline : underline;
            strike = p.strike != null ? p.strike : strike;
            hidden = p.hidden != null ? p.hidden : hidden;
            script = p.script != null ? p.script : script;
            effectsOn = (effectsOn & ~p.effectsOff) | p.effectsOn;
            effectsOff = (effectsOff & ~p.effectsOn) | p.effectsOff;
            spacing = p.spacing != null ? p.spacing : spacing;
            position = p.position != null ? p.position : position;
            positionPercent = p.positionPercent != null ? p.positionPercent : positionPercent;
            scale = p.scale != null ? p.scale : scale;
            ruby = p.ruby != null ? p.ruby : ruby;
            rubyOdf = p.rubyOdf != null ? p.rubyOdf : rubyOdf;
            charStyle = p.charStyle != null ? p.charStyle : charStyle;
            enclose = p.enclose != null ? p.enclose : enclose;
            language = p.language != null ? p.language : language;
        }

        Props copy() {
            Props p = new Props();
            p.overlay(this);
            return p;
        }
    }

    /// Paragraph formatting a style or a paragraph sets.
    static final class Para {
        /// Paragraph properties the model does not hold, as markup; never inherited.
        String markup;
        /// The paragraph's tracked formatting change (`w:pPrChange`) as markup; never inherited.
        String change;
        String align;
        Float before;
        Float after;
        Float indent;
        Float spacing;
        Boolean pageBreak;
        Boolean columnBreak;
        Boolean keepNext;
        String numId;
        Integer level;
        Integer outline;
        Float firstLine;
        Float rightIndent;
        List<TabStop> tabs;
        Boolean keepLines;
        Boolean widow;
        Boolean rtl;
        Integer shading;
        int[] border;
        /// A stated pBdr whose every side is off, as read: the model holds no border, so
        /// nothing else would say the paragraph has none.
        String borderOff;
        Integer dropCap;
        Boolean dropCapMargin;
        /// The paragraph's own frame as the file wrote it, written back unless it became a
        /// drop cap of the paragraph that follows.
        String frame;

        void overlay(Para p) {
            if (p == null) {
                return;
            }
            align = p.align != null ? p.align : align;
            before = p.before != null ? p.before : before;
            after = p.after != null ? p.after : after;
            indent = p.indent != null ? p.indent : indent;
            spacing = p.spacing != null ? p.spacing : spacing;
            pageBreak = p.pageBreak != null ? p.pageBreak : pageBreak;
            columnBreak = p.columnBreak != null ? p.columnBreak : columnBreak;
            keepNext = p.keepNext != null ? p.keepNext : keepNext;
            numId = p.numId != null ? p.numId : numId;
            level = p.level != null ? p.level : level;
            outline = p.outline != null ? p.outline : outline;
            firstLine = p.firstLine != null ? p.firstLine : firstLine;
            rightIndent = p.rightIndent != null ? p.rightIndent : rightIndent;
            tabs = p.tabs != null ? p.tabs : tabs;
            keepLines = p.keepLines != null ? p.keepLines : keepLines;
            widow = p.widow != null ? p.widow : widow;
            rtl = p.rtl != null ? p.rtl : rtl;
            shading = p.shading != null ? p.shading : shading;
            border = p.border != null ? p.border : border;
            dropCap = p.dropCap != null ? p.dropCap : dropCap;
            dropCapMargin = p.dropCapMargin != null ? p.dropCapMargin : dropCapMargin;
        }
    }

    static final class Style {
        String id;
        String name;
        String basedOn;
        String type;
        boolean custom;
        /// The customStyle attribute as written, or null.
        String customAttr;
        /// The whole element as the source wrote it.
        String raw;
        /// The source's basedOn, next, link and qFormat children, as markup, in that order.
        final StringBuilder head = new StringBuilder(); // NOPMD AvoidStringBufferField - capped at 1 KB, lives as long as one read
        /// A table style's header, band and first column fills, -1 for none.
        final int[] tableFills = {-1, -1, -1};
        final Props run = new Props();
        final Para para = new Para();
    }

    private XmlScanner scanner(String part) throws IOException {
        byte[] b = parts.get(part);
        return b == null ? null : new XmlScanner(new ByteArrayInputStream(b), budget);
    }

    private static boolean root(XmlScanner x) throws IOException {
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START) {
                return true;
            }
        }
        return false;
    }

    private Document read() throws IOException {
        readPackageRels();
        if (!parts.containsKey(main)) {
            if (parts.containsKey("EncryptedPackage") || parts.containsKey("content.xml")) {
                throw new IOException("Not a Word document");
            }
            throw new IOException("Not a Word document: the package has no main document part");
        }
        readRels(main);
        readTheme();
        readStyles();
        readNumbering();
        readNotes("footnotes", footnotes);
        readNotes("endnotes", endnotes);
        readComments();
        String title = readTitle();
        XmlScanner x = scanner(main);
        List<Block> blocks = new ArrayList<Block>();
        if (!root(x) || !"document".equals(x.name)) {
            throw new IOException("Not a Word document: the main part is not a document");
        }
        bodyNamespaces = rootNamespaces(x);
        mainNamespaces = bodyNamespaces;
        for (int e = x.next(); e != XmlScanner.END && e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START) {
                if ("body".equals(x.name)) {
                    inMainBody = true;
                    try {
                        content(x, blocks, true);
                    } finally {
                        inMainBody = false;
                    }
                } else if ("background".equals(x.name)) {
                    String c = x.attr("color");
                    background = c == null || "auto".equals(c) ? -1 : hex(c, -1);
                    x.skipElement();
                } else {
                    x.skipElement();
                }
            }
        }
        List<Block> body = new ArrayList<Block>();
        List<Integer> breaks = new ArrayList<Integer>();
        int k = 0;
        for (Block b : blocks) {
            if (b instanceof SectionBreak) {
                // a break carries the page of the section after it, Word the one before
                k++;
                if (k < sectionPages.size()) {
                    breaks.add(Integer.valueOf(body.size()));
                    SectionBreak nb = new SectionBreak(b.id(), sectionPages.get(k),
                            sectionNewPage.get(k).booleanValue());
                    // Word's only section property of the named-section kind is w:formProt,
                    // the protection of the section's form fields; it reads as protection
                    if (formProtected(sectionPages.get(k).formProtXml)) {
                        nb = nb.withSection(null, true, false, null, null);
                    }
                    Paragraph mark = ((SectionBreak) b).sectionMark;
                    body.add(mark == null ? nb : nb.withSectionMark(mark));
                }
            } else {
                body.add(b);
            }
        }
        PageSpec first = sectionPages.isEmpty() ? page : sectionPages.get(0);
        boolean track = readSettings();
        if (first != null && textFlags != 0) {
            // the settings part is read after the sections: its switches go on the first page
            PageSpec read = first;
            first = first.withTextFlags(first.textFlags | textFlags);
            keepRead(read, first);
        }
        if (first != null && (settingsFootnotes != null && first.footnoteNumbering() == null
                || settingsEndnotes != null && first.endnoteNumbering() == null)) {
            // the document's own note rules, for a first section that names none
            PageSpec read = first;
            first = first.withNoteNumbering(
                    first.footnoteNumbering() != null ? first.footnoteNumbering() : settingsFootnotes,
                    first.endnoteNumbering() != null ? first.endnoteNumbering() : settingsEndnotes);
            keepRead(read, first);
        }
        Document d = new Document(body, first, title, ids.peek(), buildComments(), track);
        if (protection != null) {
            d = d.withProtection(protection);
        }
        List<StyleDef> defs = new ArrayList<StyleDef>();
        for (Style s : styles.values()) {
            boolean character = "character".equals(s.type);
            StyleDef def = s.custom && ("paragraph".equals(s.type) || character) && s.name != null
                    ? styleDef(s.name, s.run) : null;
            if (def == null && character && s.custom && s.name != null
                    && !StyleDef.isBuiltIn(s.name)) {
                def = new StyleDef(s.name, s.run.font, 0, StyleDef.NO_COLOR, false, false, false);
            }
            if (def != null) {
                defs.add(def.withCharacter(character));
            }
        }
        if (!defs.isEmpty()) {
            d = d.withStyles(defs);
        }
        List<Source> sources = readSources();
        if (!sources.isEmpty()) {
            d = d.withSources(sources);
        }
        HeaderFooters prev = null;
        for (int i = 0; i < sectionParts.size() && i <= breaks.size(); i++) {
            String[] p = sectionParts.get(i);
            if (p == null && i > 0) {
                continue;
            }
            HeaderFooters h = p == null ? new HeaderFooters(null, null, null, null, null, null)
                    : headerSet(p, sectionTitle.get(i).booleanValue(), prev);
            prev = h;
            if (i == 0) {
                d = d.withHeaderFooters(h);
                d.hiddenDocx = h.hiddenDocx;
            } else {
                int at = breaks.get(i - 1).intValue();
                Block br = d.blocks.get(at);
                if (br instanceof SectionBreak) {
                    List<Block> nb = new ArrayList<Block>(d.blocks);
                    nb.set(at, ((SectionBreak) br).withHeaders(h));
                    d = d.withBlocks(nb);
                }
            }
        }
        // the headers and footers are read after the body: a comment anchored in one is added now
        List<Comment> allComments = buildComments();
        if (allComments.size() != d.comments.size()) {
            d = d.withComments(allComments);
        }
        if (watermark != null && watermark.length() > 0) {
            d = d.withWatermark(watermark);
        }
        // a default-looking theme read from the file is kept too, so its effects and fills survive
        if (!docTheme.isDefault() || docTheme.source() != null) {
            d = d.withThemeKept(docTheme);
        }
        d = d.withNextId(Math.max(d.nextId, ids.peek()));
        if (!subDocs.isEmpty()) {
            d = SubDocuments.wrapPlaceholders(d, subDocs);
        }
        resolveEmptySdts();
        if (!sdtWraps.isEmpty()) {
            d.sourceSdt = sdtWraps;
            d.sourceAltChunks = altChunks.isEmpty() ? null : altChunks;
        }
        Map<String, String[]> styleIds = new HashMap<String, String[]>();
        for (Style st : styles.values()) {
            if (st.name != null && st.id != null && st.id.length() > 0 && !styleIds.containsKey(st.name)) {
                styleIds.put(st.name, new String[] {st.id, st.customAttr, st.head.toString(),
                        st.raw != null && st.raw.startsWith("<w:style") && st.raw.indexOf("xmlns") < 0 ? st.raw : null});
            }
        }
        d.sourceStyleIds = styleIds;
        Map<String, StyleDef> asRead = new HashMap<String, StyleDef>();
        for (StyleDef def : d.styles) {
            asRead.put(def.name, def);
        }
        d.sourceStyleDefs = asRead;
        d.sourceBookmarkIds = bookmarkIds;
        d.sourceDocDefaults = docDefaults;
        d.language = docDefaultLanguage;
        String normal = defaultParagraphStyle == null ? null : styleLanguage(styles.get(defaultParagraphStyle));
        if (normal != null) {
            d.language = normal;
        }
        d.sourceLanguage = d.language;
        Map<String, String> langs = new HashMap<String, String>();
        for (Style st : styles.values()) {
            String l = "paragraph".equals(st.type) ? styleLanguage(st) : null;
            if (l != null && !l.equals(d.language)) {
                langs.put(st.id, l);
                if (st.name != null) {
                    langs.put(st.name, l);
                }
            }
        }
        d.styleLanguages = langs.isEmpty() ? null : langs;
        if (!commentBodies.isEmpty()) {
            d.sourceCommentBodies = commentBodies;
        }
        if (!commentBlocks.isEmpty()) {
            d.sourceCommentBlocks = commentBlocks;
        }
        if (!commentRefRuns.isEmpty()) {
            d.sourceCommentRefRuns = commentRefRuns;
        }
        d.sourceCommentStyle = commentReferenceStyle(parts.get(main));
        d.sourceCommentRefProps = commentReferenceProperties(parts.get(main));
        if (!furnitureMarkup.isEmpty()) {
            d.sourceFurniture = furnitureMarkup;
        }
        d.sourceEvenAndOdd = evenAndOdd;
        d.sourceEvenAndOddOff = evenAndOddOff;
        String numbering = relPart("numbering");
        byte[] raw = numbering == null ? null : parts.get(numbering);
        if (raw != null && !parts.containsKey(numbering.substring(0, numbering.lastIndexOf('/') + 1)
                + "_rels/" + numbering.substring(numbering.lastIndexOf('/') + 1) + ".rels")) {
            d.sourceNumbering = new String(raw, "UTF-8");
        } else if (raw != null && keptPartName(numbering) != null) {
            // it names parts of its own (picture bullets): its relationship ids are marked kept,
            // so the save carries each one, and the part it targets, into the written numbering
            String savedNs = bodyNamespaces;
            keptPart = keptPartName(numbering);
            bodyNamespaces = "";
            try {
                String root = rootElement(raw);
                String run = root.length() == 0 ? null : keptRun(root);
                d.sourceNumbering = run == null ? null : DocxWriter.XML + run;
            } finally {
                keptPart = null;
                bodyNamespaces = savedNs;
            }
        }
        return d;
    }

    /// The set a section's references give. A default slot it does not name is inherited from
    /// the set before it, as Word does; an even slot counts only when the settings turn odd and
    /// even pages on, and one equal to the default reads as no even pair.
    private HeaderFooters headerSet(String[] p, boolean title, HeaderFooters prev)
            throws IOException {
        List<Block> h = p[0] != null ? furnitureOrEmpty(p[0]) : prev == null ? null : prev.header;
        List<Block> f = p[3] != null ? furnitureOrEmpty(p[3]) : prev == null ? null : prev.footer;
        List<Block> fh = title ? furnitureOrEmpty(p[1]) : null;
        List<Block> ff = title ? furnitureOrEmpty(p[4]) : null;
        // with odd and even pages on, an even slot the section does not name is inherited
        // from the section before it, and the first section has none: its even pages are bare
        List<Block> eh = !evenAndOdd ? null : p[2] != null ? furnitureOrEmpty(p[2])
                : inheritedEven(prev == null ? null : prev.evenHeader, prev, true);
        List<Block> ef = !evenAndOdd ? null : p[5] != null ? furnitureOrEmpty(p[5])
                : inheritedEven(prev == null ? null : prev.evenFooter, prev, false);
        HeaderFooters set = new HeaderFooters(h, f, fh, ff, eh, ef);
        if (eh != null && HeaderFooters.sameBlocks(eh, set.header)) {
            eh = null;
        }
        if (ef != null && HeaderFooters.sameBlocks(ef, set.footer)) {
            ef = null;
        }
        if (evenAndOdd && (eh != null || ef != null)) {
            // one side differing keeps the pair: the other side is the default again
            return hidden(new HeaderFooters(h, f, fh, ff, eh != null ? eh : set.header,
                    ef != null ? ef : set.footer), p, title);
        }
        return hidden(new HeaderFooters(h, f, fh, ff, null, null), p, title);
    }

    /// The even header (or footer) a section that names none inherits: the previous set's even
    /// one, its default when that set read its even pages as equal to the default, and nothing
    /// at all (a blank page top) before the first section.
    private static List<Block> inheritedEven(List<Block> even, HeaderFooters prev,
            boolean header) {
        if (prev == null) {
            return new ArrayList<Block>();
        }
        if (even != null) {
            return even;
        }
        return header ? prev.header : prev.footer;
    }

    /// `set` holding, as written, the parts `p` names for page kinds the section does not
    /// show, so a save keeps them.
    private HeaderFooters hidden(HeaderFooters set, String[] p, boolean title) throws IOException {
        int[] slots = {1, 2, 4, 5};
        String[] kept = null;
        for (int k = 0; k < slots.length; k++) {
            int s = slots[k];
            boolean shown = s == 1 || s == 4 ? title : evenAndOdd;
            if (shown || p[s] == null) {
                continue;
            }
            String markup = hiddenMarkup(p[s]);
            if (markup != null) {
                if (kept == null) {
                    kept = new String[4];
                }
                kept[k] = markup;
            }
        }
        set.hiddenDocx = kept;
        return set;
    }

    /// The kept markup of a header or footer part read only to be written back, or null.
    private String hiddenMarkup(String part) throws IOException {
        int had = furnitureMarkup.size();
        String mark = watermark;
        furniture(part);
        watermark = mark;
        if (furnitureMarkup.size() == had) {
            // a part whose only content is a watermark shape models as nothing; a page the
            // section does not show still holds it, so its markup goes back as the file had it
            // when it names no other part
            byte[] data = parts.get(part);
            if (data != null && watermarkOf(data) != null) {
                String raw = rootElement(data);
                if (raw.indexOf("r:id=") < 0 && raw.indexOf("r:embed=") < 0) {
                    return raw;
                }
            }
            return null;
        }
        return (String) furnitureMarkup.remove(furnitureMarkup.size() - 1)[1];
    }

    private List<Block> furnitureOrEmpty(String part) throws IOException {
        List<Block> b = furniture(part);
        return b == null ? new ArrayList<Block>() : b;
    }

    /// The blocks of a header or footer part, read against that part's own relationships.
    private List<Block> furniture(String part) throws IOException {
        if (part == null || !parts.containsKey(part)) {
            return null;
        }
        Map<String, String[]> saved = new HashMap<String, String[]>(rels);
        rels.clear();
        readRels(part);
        List<Block> out = new ArrayList<Block>();
        String mark = watermarkOf(parts.get(part));
        if (mark != null) {
            watermark = mark;
        }
        try {
            XmlScanner x = scanner(part);
            skipPict = mark != null;
            if (root(x)) {
                keptPart = keptPartName(part);
                bodyNamespaces = rootNamespaces(x);
                content(x, out, false);
                keptFurniture = keptRun(rootElement(parts.get(part)));
            }
        } finally {
            skipPict = false;
            keptPart = null;
            bodyNamespaces = mainNamespaces;
            rels.clear();
            rels.putAll(saved);
        }
        if (mark != null) {
            // the watermark's own paragraph is not header text
            for (int i = 0; i < out.size(); i++) {
                Block b = out.get(i);
                if (b instanceof Paragraph && ((Paragraph) b).plainText().length() == 0) {
                    out.remove(i);
                    break;
                }
            }
        }
        if (keptFurniture != null) {
            // a header with a watermark is kept for that watermark only
            furnitureMarkup.add(new Object[] {out.toArray(new Block[out.size()]), keptFurniture, mark});
            keptFurniture = null;
        }
        return out;
    }

    // per header or footer part read: {its blocks, its markup, its watermark or null}
    private final List<Object[]> furnitureMarkup = new ArrayList<Object[]>();
    private String keptFurniture;

    /// The character style id the first comment reference of `data` runs in, or null.
    static String commentReferenceStyle(byte[] data) throws IOException {
        if (data == null) {
            return null;
        }
        String s = new String(data, "UTF-8");
        int ref = s.indexOf("<w:commentReference");
        if (ref < 0) {
            return null;
        }
        int run = Math.max(s.lastIndexOf("<w:r>", ref), s.lastIndexOf("<w:r ", ref));
        if (run < 0) {
            return null;
        }
        String mark = "<w:rStyle w:val=\"";
        int at = s.indexOf(mark, run);
        if (at < 0 || at > ref) {
            return null;
        }
        int end = s.indexOf('"', at + mark.length());
        String id = end < 0 ? null : s.substring(at + mark.length(), end);
        return id == null || id.length() == 0 || id.indexOf('<') >= 0 || id.indexOf('&') >= 0
                ? null : id;
    }

    /// The run properties (`<w:rPr>` as written) of the run holding each comment reference of
    /// `data`, keyed by the model's comment id ("c" plus the source id), so a save writes each
    /// reference in the formatting the source gave it (an underline, a size, a style). Null
    /// when no reference run states properties.
    static Map<String, String> commentReferenceProperties(byte[] data) throws IOException {
        if (data == null) {
            return null;
        }
        String s = new String(data, "UTF-8");
        Map<String, String> out = null;
        String mark = "<w:commentReference";
        int ref = s.indexOf(mark);
        while (ref >= 0) {
            int next = s.indexOf(mark, ref + mark.length());
            int run = Math.max(s.lastIndexOf("<w:r>", ref), s.lastIndexOf("<w:r ", ref));
            int gt = s.indexOf('>', ref);
            String idMark = "w:id=\"";
            int at = s.indexOf(idMark, ref);
            if (run >= 0 && gt > 0 && at > 0 && at < gt) {
                int idEnd = s.indexOf('"', at + idMark.length());
                int pr = s.indexOf("<w:rPr>", run);
                int prEnd = pr < 0 ? -1 : s.indexOf("</w:rPr>", pr);
                int runEnd = s.indexOf("</w:r>", run);
                // the properties must be this run's own: before the reference, with no run
                // closing between the run's start and the reference
                if (idEnd > 0 && pr > 0 && prEnd > pr && prEnd < ref
                        && (runEnd < 0 || runEnd > ref)) {
                    String props = s.substring(pr, prEnd + "</w:rPr>".length());
                    if (props.length() > "<w:rPr></w:rPr>".length()) {
                        if (out == null) {
                            out = new HashMap<String, String>();
                        }
                        out.put("c" + s.substring(at + idMark.length(), idEnd), props);
                    }
                }
            }
            ref = next;
        }
        return out;
    }

    /// The root element of an XML part as text, from its first tag to the end.
    private static String rootElement(byte[] data) throws IOException {
        String s = new String(data, "UTF-8");
        int i = s.indexOf('<');
        while (i >= 0 && i + 1 < s.length() && (s.charAt(i + 1) == '?' || s.charAt(i + 1) == '!')) {
            i = s.indexOf('<', i + 1);
        }
        int end = s.lastIndexOf('>');
        return i < 0 || end < i ? "" : s.substring(i, end + 1);
    }

    /// The text of a Word watermark in a header part: a VML shape whose id names it a
    /// watermark, its words in a text path. Null when the part has none.
    static String watermarkOf(byte[] data) {
        if (data == null) {
            return null;
        }
        String s;
        try {
            s = new String(data, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return null;
        }
        int at = s.indexOf("WaterMarkObject");
        if (at < 0) {
            return null;
        }
        int tp = s.indexOf("textpath", at);
        while (tp > 0) {
            int str = s.indexOf("string=\"", tp);
            int close = s.indexOf('>', tp);
            if (str > 0 && (close < 0 || str < close)) {
                int end = s.indexOf('"', str + 8);
                if (end > str) {
                    return unescape(s.substring(str + 8, end));
                }
            }
            tp = s.indexOf("textpath", tp + 8);
        }
        return null;
    }

    static String unescape(String v) {
        if (v.indexOf('&') < 0) {
            return v;
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '&') {
                int semi = v.indexOf(';', i);
                if (semi > i) {
                    String ent = v.substring(i + 1, semi);
                    String r = "amp".equals(ent) ? "&" : "lt".equals(ent) ? "<"
                            : "gt".equals(ent) ? ">" : "quot".equals(ent) ? "\""
                            : "apos".equals(ent) ? "'" : null;
                    if (r != null) {
                        b.append(r);
                        i = semi;
                        continue;
                    }
                }
            }
            b.append(c);
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ package plumbing

    private void readPackageRels() throws IOException {
        XmlScanner x = scanner("_rels/.rels");
        if (x == null) {
            return;
        }
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && "Relationship".equals(x.name)) {
                String type = x.attr("Type");
                String target = x.attr("Target");
                if (type != null && target != null && type.endsWith(REL_OFFICE)) {
                    main = ZipParts.resolve("", target);
                }
            }
        }
    }

    private void readRels(String part) throws IOException {
        int slash = part.lastIndexOf('/');
        String relsPart = part.substring(0, slash + 1) + "_rels/" + part.substring(slash + 1)
                + ".rels";
        XmlScanner x = scanner(relsPart);
        if (x == null) {
            return;
        }
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && "Relationship".equals(x.name)) {
                String id = x.attr("Id");
                String type = x.attr("Type");
                String target = x.attr("Target");
                if (id == null || target == null) {
                    continue;
                }
                boolean external = "External".equals(x.attr("TargetMode"));
                rels.put(id, new String[] {type == null ? "" : type,
                        external ? target : ZipParts.resolve(part, target), external ? "1" : ""});
            }
        }
    }

    private String relPart(String suffix) {
        for (String[] r : rels.values()) {
            if (r[0].endsWith("/" + suffix) && r[2].length() == 0) {
                return r[1];
            }
        }
        String guess = "word/" + suffix + ".xml";
        return parts.containsKey(guess) ? guess : null;
    }

    private void readTheme() throws IOException {
        String part = relPart("theme");
        XmlScanner x = part == null ? null : scanner(part);
        if (x == null) {
            return;
        }
        String which = null;
        int[] colors = new int[DocTheme.COLORS];
        java.util.Arrays.fill(colors, -1);
        int slot = -1;
        boolean inScheme = false;
        String name = null;
        String extra = null;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START) {
                if ("theme".equals(x.name) && name == null) {
                    name = x.attr("name");
                } else if ("clrScheme".equals(x.name)) {
                    inScheme = true;
                } else if ("cn1theme".equals(x.name)) {
                    extra = x.attr("v");
                } else if (inScheme && slot >= 0 && ("srgbClr".equals(x.name)
                        || "sysClr".equals(x.name))) {
                    String v = "sysClr".equals(x.name) ? x.attr("lastClr") : x.attr("val");
                    colors[slot] = DrawingShape.parseHex(v, -1);
                    slot = -1;
                } else if (inScheme) {
                    slot = schemeSlot(x.name);
                }
                if ("majorFont".equals(x.name) || "minorFont".equals(x.name)) {
                    which = x.name;
                } else if ("latin".equals(x.name) && which != null) {
                    String face = x.attr("typeface");
                    if (face != null && face.length() > 0) {
                        if ("majorFont".equals(which)) {
                            majorFont = face;
                        } else {
                            minorFont = face;
                        }
                    }
                    which = null;
                }
            } else if (e == XmlScanner.END && "clrScheme".equals(x.name)) {
                inScheme = false;
            }
        }
        DocTheme t = DocTheme.of(name, colors, majorFont, minorFont);
        DocTheme kept = DocTheme.decode(extra);
        if (kept != null) {
            t = t.withStyleSet(kept.styleSet).withSpacing(kept.spacing)
                    .withEffects(kept.effects);
        }
        docTheme = t;
        // kept verbatim, with the parts it names of its own (a picture fill) when every one of
        // them is a picture the writer can declare
        byte[] raw = parts.get(part);
        String rels = part.substring(0, part.lastIndexOf('/') + 1) + "_rels/"
                + part.substring(part.lastIndexOf('/') + 1) + ".rels";
        if (raw == null) {
            return;
        }
        if (!parts.containsKey(rels)) {
            docTheme = t.withSource(new String(raw, "UTF-8"));
            return;
        }
        List<String> names = new ArrayList<String>();
        List<byte[]> data = new ArrayList<byte[]>();
        String keptRels = themeRels(part, rels, names, data);
        if (keptRels != null) {
            docTheme = t.withSource(new String(raw, "UTF-8"))
                    .withSourceParts(keptRels, names.toArray(new String[names.size()]),
                            data.toArray(new byte[data.size()][]));
        }
    }

    /// The theme's relationships with every internal target renamed to
    /// `media/cn1theme<n>.<ext>` beside the theme, filling `names` and `data` with those
    /// part names and the source bytes; null when a target is missing or not a known picture.
    private String themeRels(String part, String relsPart, List<String> names, List<byte[]> data)
            throws IOException {
        XmlScanner x = scanner(relsPart);
        if (x == null) {
            return null;
        }
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" "
                + "standalone=\"yes\"?>\n<Relationships xmlns=\"http://schemas.openxmlformats.org/"
                + "package/2006/relationships\">");
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START || !"Relationship".equals(x.name)) {
                continue;
            }
            String id = x.attr("Id");
            String type = x.attr("Type");
            String target = x.attr("Target");
            if (id == null || type == null || target == null) {
                return null;
            }
            boolean external = "External".equals(x.attr("TargetMode"));
            if (!external) {
                String path = ZipParts.resolve(part, target);
                byte[] bytes = parts.get(path);
                String ext = DocTheme.pictureExtension(path);
                if (bytes == null || ext == null) {
                    return null;
                }
                target = "media/cn1theme" + (names.size() + 1) + "." + ext;
                names.add("word/theme/" + target);
                data.add(bytes);
            }
            b.append("<Relationship Id=\"").append(DocReader.esc(id)).append("\" Type=\"")
                    .append(DocReader.esc(type)).append("\" Target=\"")
                    .append(DocReader.esc(target))
                    .append(external ? "\" TargetMode=\"External\"/>" : "\"/>");
        }
        return b.append("</Relationships>").toString();
    }

    /// The document's theme, as `theme1.xml` gives it.
    private DocTheme docTheme = DocTheme.OFFICE;

    private static int schemeSlot(String n) {
        for (int i = 0; i < DocTheme.COLORS; i++) {
            if (DocTheme.schemeName(i).equals(n)) {
                return i;
            }
        }
        return -1;
    }

    private String readTitle() throws IOException {
        XmlScanner x = scanner("docProps/core.xml");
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

    /// The editing restriction `w:documentProtection` sets, when enforced.
    private String protection;

    /// Reads change tracking, which it answers, and the editing restriction.
    private NoteNumbering settingsFootnotes;
    private NoteNumbering settingsEndnotes;

    private static void keepRead(PageSpec read, PageSpec copy) {
        copy.typeXml = read.typeXml;
        copy.pgNumTypeXml = read.pgNumTypeXml;
        copy.formProtXml = read.formProtXml;
        copy.paperSrcXml = read.paperSrcXml;
        copy.noEndnoteXml = read.noEndnoteXml;
        copy.footnoteColumnsXml = read.footnoteColumnsXml;
        copy.sectPrChangeXml = read.sectPrChangeXml;
        copy.pgBordersXml = read.pgBordersXml;
        copy.colsXml = read.colsXml;
    }

    /// Reads a `w:footnotePr` or `w:endnotePr`, the scanner on its start tag.
    static NoteNumbering notePr(XmlScanner x, boolean endnote) throws IOException {
        NoteNumbering n = endnote ? NoteNumbering.ENDNOTES : NoteNumbering.FOOTNOTES;
        for (int e = x.next(); e != XmlScanner.END && e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            String v = x.attr("val");
            if ("numFmt".equals(x.name)) {
                n = n.withFormat("chicago".equals(v) ? NoteNumbering.FORMAT_SYMBOLS : numberFormat(v));
            } else if ("numStart".equals(x.name)) {
                n = n.withStart(x.intAttr("val", 1));
            } else if ("numRestart".equals(x.name)) {
                n = n.withRestart("eachSect".equals(v) ? NoteNumbering.RESTART_SECTION
                        : "eachPage".equals(v) ? NoteNumbering.RESTART_PAGE : NoteNumbering.RESTART_CONTINUOUS);
            } else if ("pos".equals(x.name)) {
                n = n.withPosition("beneathText".equals(v) ? NoteNumbering.POSITION_BENEATH_TEXT
                        : "sectEnd".equals(v) ? NoteNumbering.POSITION_SECTION_END
                        : "docEnd".equals(v) ? NoteNumbering.POSITION_DOCUMENT_END
                        : NoteNumbering.POSITION_PAGE_BOTTOM);
            }
            x.skipElement();
        }
        return n;
    }

    private boolean readSettings() throws IOException {
        String part = relPart("settings");
        XmlScanner x = part == null ? null : scanner(part);
        if (x == null) {
            return false;
        }
        boolean track = false;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && ("footnotePr".equals(x.name) || "endnotePr".equals(x.name))) {
                if ("endnotePr".equals(x.name)) {
                    settingsEndnotes = notePr(x, true);
                } else {
                    settingsFootnotes = notePr(x, false);
                }
            } else if (e == XmlScanner.START && "trackRevisions".equals(x.name)) {
                track = onOff(x);
            } else if (e == XmlScanner.START && "autoHyphenation".equals(x.name)) {
                textFlags = onOff(x) ? textFlags | PageSpec.HYPHENATE : textFlags & ~PageSpec.HYPHENATE;
            } else if (e == XmlScanner.START && "characterSpacingControl".equals(x.name)) {
                if ("compressPunctuation".equals(x.attr("val"))) {
                    textFlags |= PageSpec.COMPRESS_PUNCTUATION;
                }
            } else if (e == XmlScanner.START && "evenAndOddHeaders".equals(x.name)) {
                evenAndOdd = onOff(x);
                evenAndOddOff = !evenAndOdd;
            } else if (e == XmlScanner.START && "documentProtection".equals(x.name)) {
                String edit = x.attr("edit");
                String on = x.attr("enforcement");
                if (edit != null && edit.length() > 0 && !"none".equals(edit)
                        && ("1".equals(on) || "true".equals(on) || "on".equals(on))) {
                    protection = edit;
                }
            }
        }
        return track;
    }

    /// The bibliography sources in the package's `b:Sources` custom XML part.
    private List<Source> readSources() throws IOException {
        List<Source> out = new ArrayList<Source>();
        for (String name : parts.keySet()) {
            if (!name.startsWith("customXml/item") || name.indexOf("Props") >= 0
                    || !name.endsWith(".xml")) {
                continue;
            }
            XmlScanner x = scanner(name);
            if (x == null || !root(x) || !"Sources".equals(x.name)) {
                continue;
            }
            for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
                if (e == XmlScanner.START && "Source".equals(x.name)) {
                    String raw = x.rawElement();
                    XmlScanner sx = new XmlScanner(new ByteArrayInputStream(raw.getBytes("UTF-8")));
                    sx.next();
                    Source src = readSource(sx);
                    if (src != null) {
                        out.add(bibliographyOnly(raw) ? src.withMarkup(raw) : src);
                    }
                }
            }
        }
        return out;
    }

    /// Whether every element of a `b:Source` is in the bibliography namespace as `b:` or
    /// unprefixed, with no declaration of its own, so it means the same in the writer's part.
    static boolean bibliographyOnly(String raw) {
        if (raw.indexOf("xmlns") >= 0) {
            return false;
        }
        for (int i = raw.indexOf('<'); i >= 0; i = raw.indexOf('<', i + 1)) {
            int n = raw.charAt(i + 1) == '/' ? i + 2 : i + 1;
            int end = n;
            while (end < raw.length() && raw.charAt(end) > ' ' && raw.charAt(end) != '>'
                    && raw.charAt(end) != '/') {
                end++;
            }
            int colon = raw.indexOf(':', n);
            if (colon >= 0 && colon < end && !raw.startsWith("b:", n)) {
                return false;
            }
        }
        return true;
    }

    private static Source readSource(XmlScanner x) throws IOException {
        String[] f = new String[6];
        StringBuilder authors = new StringBuilder();
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                return null;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if ("Author".equals(n)) {
                authors(x, authors);
                continue;
            }
            int slot = "Tag".equals(n) ? 0 : "SourceType".equals(n) ? 1 : "Title".equals(n) ? 2
                    : "Year".equals(n) ? 3 : "Publisher".equals(n) || "JournalName".equals(n)
                    || "InternetSiteTitle".equals(n) ? 4 : "URL".equals(n) ? 5 : -1;
            if (slot < 0) {
                x.skipElement();
            } else {
                f[slot] = x.elementText().trim();
            }
        }
        if (f[0] == null || f[0].length() == 0) {
            return null;
        }
        return new Source(f[0], f[1], authors.toString(), f[2], f[3], f[4], f[5]);
    }

    /// Word nests authors as `Author/Author/NameList/Person` or `Author/Author/Corporate`.
    private static void authors(XmlScanner x, StringBuilder out) throws IOException {
        String last = null;
        String first = null;
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                return;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("Corporate".equals(x.name)) {
                appendAuthor(out, x.elementText().trim());
            } else if ("Last".equals(x.name)) {
                last = x.elementText().trim();
            } else if ("First".equals(x.name)) {
                first = x.elementText().trim();
            } else if ("Person".equals(x.name)) {
                authors(x, out);
            } else if ("Author".equals(x.name) || "NameList".equals(x.name)) {
                authors(x, out);
            } else {
                x.skipElement();
            }
        }
        if (last != null) {
            appendAuthor(out, first == null || first.length() == 0 ? last : first + " " + last);
        }
    }

    private static void appendAuthor(StringBuilder out, String name) {
        if (name.length() == 0) {
            return;
        }
        if (out.length() > 0) {
            out.append("; ");
        }
        out.append(name);
    }

    // ------------------------------------------------------------------ styles

    /// Reads one conditional part of a table style, keeping the fill of the parts a custom
    /// style paints: the header row, the row bands and the first column.
    private static void tableStyleFill(XmlScanner x, int[] fills) throws IOException {
        String type = x.attr("type");
        int slot = "firstRow".equals(type) ? 0 : "band1Horz".equals(type) ? 1 : "firstCol".equals(type) ? 2 : -1;
        int depth = 1;
        for (int g = x.next(); g != XmlScanner.EOF; g = x.next()) {
            if (g == XmlScanner.END) {
                depth--;
                if (depth == 0) {
                    return;
                }
            } else if (g == XmlScanner.START) {
                if ("shd".equals(x.name) && slot >= 0) {
                    fills[slot] = Table.hex(x.attr("fill"));
                }
                depth++;
            }
        }
    }

    private void readStyles() throws IOException {
        String part = relPart("styles");
        XmlScanner x = part == null ? null : scanner(part);
        if (x == null) {
            return;
        }
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            if ("docDefaults".equals(x.name)) {
                // kept as written: the model flattens these defaults into every run it reads,
                // so a save repeats the source's own rather than the writer's
                String raw = x.rawElement();
                docDefaults = wordOnly(raw) ? raw : null;
                docDefaultLanguage = wordLanguage(rPrOf(raw));
                XmlScanner dx = new XmlScanner(new ByteArrayInputStream(raw.getBytes("UTF-8")));
                defaultWidow = Boolean.FALSE;
                for (int f = dx.next(); f != XmlScanner.EOF; f = dx.next()) {
                    if (f == XmlScanner.START && "rPr".equals(dx.name)) {
                        runProps(dx, defaults);
                    } else if (f == XmlScanner.START && "widowControl".equals(dx.name)) {
                        defaultWidow = Boolean.valueOf(onOff(dx));
                    }
                }
            } else if ("rPr".equals(x.name)) {
                runProps(x, defaults);
            } else if ("style".equals(x.name)) {
                Style s = new Style();
                s.id = x.attr("styleId");
                s.type = x.attr("type");
                s.custom = onOffAttr(x.attr("customStyle"));
                s.customAttr = x.attr("customStyle");
                boolean isDefault = onOffAttr(x.attr("default"));
                // the element as the source wrote it, for the writer to repeat while the
                // style is unedited; its children are read from that copy
                s.raw = x.rawElement();
                XmlScanner sx = new XmlScanner(new ByteArrayInputStream(s.raw.getBytes("UTF-8")));
                sx.next();
                for (int f = sx.next(); f != XmlScanner.END && f != XmlScanner.EOF; f = sx.next()) {
                    if (f != XmlScanner.START) {
                        continue;
                    }
                    if ("name".equals(sx.name)) {
                        s.name = sx.attr("val");
                        sx.skipElement();
                    } else if ("basedOn".equals(sx.name)) {
                        s.basedOn = sx.attr("val");
                        headChild(s.head, "basedOn", s.basedOn);
                        sx.skipElement();
                    } else if ("next".equals(sx.name) || "link".equals(sx.name)
                            || "qFormat".equals(sx.name)) {
                        headChild(s.head, sx.name, sx.attr("val"));
                        sx.skipElement();
                    } else if ("rPr".equals(sx.name)) {
                        runProps(sx, s.run);
                    } else if ("pPr".equals(sx.name)) {
                        paraProps(sx, s.para, null);
                    } else if ("tblStylePr".equals(sx.name)) {
                        tableStyleFill(sx, s.tableFills);
                    } else {
                        sx.skipElement();
                    }
                }
                if (s.id != null) {
                    styles.put(s.id, s);
                    if (isDefault && "paragraph".equals(s.type)) {
                        defaultParagraphStyle = s.id;
                    }
                }
            } else if (!"styles".equals(x.name)) {
                x.skipElement();
            }
        }
    }

    /// Whether every element of `raw` is spelled with the `w` prefix and no attribute names
    /// another namespace, so it can stand in a part whose root declares only the writer's.
    static boolean wordOnly(String raw) {
        for (int i = raw.indexOf('<'); i >= 0; i = raw.indexOf('<', i + 1)) {
            if (!raw.startsWith("<w:", i) && !raw.startsWith("</w:", i)) {
                return false;
            }
        }
        // only markup names a namespace; a colon in the text between tags is just text
        for (int lt = raw.indexOf('<'); lt >= 0; lt = raw.indexOf('<', lt + 1)) {
            int gt = raw.indexOf('>', lt);
            if (gt < 0) {
                return false;
            }
            boolean quoted = false;
            for (int i = lt; i < gt; i++) {
                char c = raw.charAt(i);
                if (c == '"') {
                    quoted = !quoted;
                } else if (c == ':' && !quoted && !raw.startsWith(" xml:space=", i - 4)
                        && (i < 2 || raw.charAt(i - 1) != 'w' || isNameChar(raw.charAt(i - 2)))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isNameChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9';
    }

    private static void headChild(StringBuilder b, String name, String val) {
        if (b.length() < 1024) {
            b.append("<w:").append(name);
            if (val != null) {
                b.append(" w:val=\"").append(attrEsc(val)).append('"');
            }
            b.append("/>");
        }
    }

    /// The definition a custom style's own run formatting makes, or null when it sets none.
    static StyleDef styleDef(String name, Props p) {
        boolean bold = Boolean.TRUE.equals(p.bold);
        boolean italic = Boolean.TRUE.equals(p.italic);
        boolean underline = Boolean.TRUE.equals(p.underline);
        if (p.font == null && p.size == null && p.color == null && !bold && !italic
                && !underline || StyleDef.isBuiltIn(name)) {
            return null;
        }
        return new StyleDef(name, p.font, p.size == null ? 0 : p.size.floatValue(),
                p.color == null ? StyleDef.NO_COLOR : p.color.intValue(), bold, italic, underline);
    }

    /// The run formatting a style gives, with everything it is based on.
    /// The display name of a custom character style, or null when the id names none.
    private String customCharStyle(String id) {
        Style s = id == null ? null : styles.get(id);
        return s != null && s.custom && "character".equals(s.type) && s.name != null
                && !StyleDef.isBuiltIn(s.name) ? s.name : null;
    }

    private Props styleRun(String id) {
        Props out = new Props();
        styleRun(id, out, 0);
        return out;
    }

    private void styleRun(String id, Props out, int depth) {
        Style s = id == null ? null : styles.get(id);
        if (s == null || depth > 20) {
            return;
        }
        styleRun(s.basedOn, out, depth + 1);
        out.overlay(s.run);
    }

    private Para stylePara(String id) {
        Para out = new Para();
        stylePara(id, out, 0);
        return out;
    }

    private void stylePara(String id, Para out, int depth) {
        Style s = id == null ? null : styles.get(id);
        if (s == null || depth > 20) {
            return;
        }
        stylePara(s.basedOn, out, depth + 1);
        out.overlay(s.para);
    }

    /// Our name for a style: `Heading1`..`Heading6`, `Title`, `Quote`, `Code`, `Normal`, or the
    /// style's own name.
    private String styleName(String id) {
        Style s = id == null ? null : styles.get(id);
        String name = s != null && s.name != null ? s.name : id;
        if (name == null) {
            return "Normal";
        }
        String fold = Ids.asciiLower(name).replace(" ", "");
        if (fold.startsWith("heading") && fold.length() == 8 && fold.charAt(7) >= '1'
                && fold.charAt(7) <= '6') {
            return "Heading" + fold.charAt(7);
        }
        if ("title".equals(fold)) {
            return "Title";
        }
        if ("quote".equals(fold) || "intensequote".equals(fold)) {
            return "Quote";
        }
        if ("normal".equals(fold)) {
            return "Normal";
        }
        if (fold.indexOf("code") >= 0 || "htmlpreformatted".equals(fold)) {
            return "Code";
        }
        // an outline level is a property of the paragraph, never a rename: a custom style
        // with one (Schedule-1Title at level 0) keeps its own name, and the level is carried
        // by Paragraph.outlineLevel
        return name;
    }

    // ------------------------------------------------------------------ numbering

    private void readNumbering() throws IOException {
        String part = relPart("numbering");
        XmlScanner x = part == null ? null : scanner(part);
        if (x == null) {
            return;
        }
        // a list style's definition is linked by name: Word and Pages write the numbering a
        // paragraph names as an empty definition with a numStyleLink, and the levels under
        // the definition carrying the same name as its styleLink
        Map<String, String> linksTo = new HashMap<String, String>();
        Map<String, String> linkedBy = new HashMap<String, String>();
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            if ("abstractNum".equals(x.name)) {
                String id = x.attr("abstractNumId");
                String[] formats = new String[9];
                String[] texts = new String[9];
                int[] starts = new int[9];
                int level = -1;
                int depth = 1;
                while (depth > 0) {
                    int f = x.next();
                    if (f == XmlScanner.EOF) {
                        break;
                    }
                    if (f == XmlScanner.END) {
                        depth--;
                        continue;
                    }
                    if (f != XmlScanner.START) {
                        continue;
                    }
                    depth++;
                    if ("lvl".equals(x.name)) {
                        level = x.intAttr("ilvl", -1);
                    } else if (level >= 0 && level < 9 && "numFmt".equals(x.name)) {
                        formats[level] = x.attr("val");
                    } else if (level >= 0 && level < 9 && "lvlText".equals(x.name)) {
                        texts[level] = x.attr("val");
                    } else if (level >= 0 && level < 9 && "start".equals(x.name)) {
                        starts[level] = x.intAttr("val", 1);
                    } else if (id != null && "numStyleLink".equals(x.name) && x.attr("val") != null) {
                        linksTo.put(id, x.attr("val"));
                    } else if (id != null && "styleLink".equals(x.name) && x.attr("val") != null) {
                        linkedBy.put(x.attr("val"), id);
                    }
                }
                if (id != null) {
                    abstractFormats.put(id, formats);
                    abstractTexts.put(id, texts);
                    abstractStarts.put(id, starts);
                }
            } else if ("num".equals(x.name)) {
                String id = x.attr("numId");
                int[] overrides = new int[9];
                int level = -1;
                int depth = 1;
                while (depth > 0) {
                    int f = x.next();
                    if (f == XmlScanner.EOF) {
                        break;
                    }
                    if (f == XmlScanner.END) {
                        depth--;
                        continue;
                    }
                    if (f != XmlScanner.START) {
                        continue;
                    }
                    depth++;
                    if ("abstractNumId".equals(x.name) && id != null) {
                        numToAbstract.put(id, x.attr("val"));
                    } else if ("lvlOverride".equals(x.name)) {
                        level = x.intAttr("ilvl", -1);
                    } else if ("startOverride".equals(x.name) && level >= 0 && level < 9) {
                        overrides[level] = Math.max(1, x.intAttr("val", 1));
                    }
                }
                if (id != null) {
                    numOverrides.put(id, overrides);
                }
            }
        }
        for (Map.Entry<String, String> link : linksTo.entrySet()) {
            String target = linkedBy.get(link.getValue());
            if (target != null && abstractFormats.containsKey(target)) {
                abstractFormats.put(link.getKey(), abstractFormats.get(target));
                abstractStarts.put(link.getKey(), abstractStarts.get(target));
            }
        }
    }

    // ------------------------------------------------------------------ notes and comments

    private void readNotes(String kind, Map<String, List<Block>> into) throws IOException {
        String part = relPart(kind);
        XmlScanner x = part == null ? null : scanner(part);
        if (x == null) {
            return;
        }
        String element = kind.substring(0, kind.length() - 1);
        if (!root(x)) {
            return;
        }
        // read against the part's own relationships, so what is kept as read names them
        Map<String, String[]> saved = enterPart(part, rootNamespaces(x));
        try {
            for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
                if (e == XmlScanner.START && element.equals(x.name)) {
                    String id = x.attr("id");
                    String type = x.attr("type");
                    List<Block> blocks = new ArrayList<Block>();
                    content(x, blocks, false);
                    if (id != null && (type == null || "normal".equals(type))) {
                        into.put(id, blocks);
                    }
                }
            }
        } finally {
            leavePart(saved);
        }
    }

    /// Makes `part` (beside the main part) the one being read: its relationships replace the
    /// main part's and markup kept as read names them (see #keptRun). Returns what
    /// #leavePart restores.
    private Map<String, String[]> enterPart(String part, String namespaces) throws IOException {
        Map<String, String[]> saved = new HashMap<String, String[]>(rels);
        rels.clear();
        readRels(part);
        keptPart = keptPartName(part);
        bodyNamespaces = namespaces;
        return saved;
    }

    private void leavePart(Map<String, String[]> saved) {
        keptPart = null;
        bodyNamespaces = mainNamespaces;
        rels.clear();
        rels.putAll(saved);
    }

    private void readComments() throws IOException {
        String part = relPart("comments");
        XmlScanner x = part == null ? null : scanner(part);
        if (x == null) {
            return;
        }
        readCommentParagraphs(part);
        if (!root(x)) {
            return;
        }
        // read against the part's own relationships, so a picture in a comment is kept
        Map<String, String[]> saved = enterPart(part, rootNamespaces(x));
        try {
            readComments(x);
        } finally {
            leavePart(saved);
        }
    }

    private void readComments(XmlScanner x) throws IOException {
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && "comment".equals(x.name)) {
                String id = x.attr("id");
                String author = x.attr("author");
                String date = x.attr("date");
                List<Block> blocks = new ArrayList<Block>();
                String raw = x.rawElement();
                XmlScanner cx = new XmlScanner(new ByteArrayInputStream(raw.getBytes("UTF-8")));
                cx.next();
                content(cx, blocks, false);
                StringBuilder text = new StringBuilder();
                for (int i = 0; i < blocks.size(); i++) {
                    if (i > 0) {
                        text.append('\n');
                    }
                    Document.appendPlainText(text, blocks.get(i));
                }
                if (id != null) {
                    commentData.put(id, new String[] {author, date, text.toString()});
                    String body = commentBody(raw);
                    if (body != null) {
                        commentBodies.put("c" + id, new String[] {text.toString(), body});
                    } else if (!blocks.isEmpty()) {
                        commentBlocks.put("c" + id, blocks);
                        String ref = annotationRun(raw);
                        if (ref != null) {
                            commentRefRuns.put("c" + id, ref);
                        }
                    }
                }
            }
        }
    }

    // the paragraphs of each comment as the source wrote them, by model comment id, with the
    // plain text they were read as: {text, markup}
    private final Map<String, String[]> commentBodies = new HashMap<String, String[]>();

    // the w:annotationRef run of each comment in commentBlocks, by model comment id
    private final Map<String, String> commentRefRuns = new HashMap<String, String>();

    /// The run of a `w:comment` that holds its w:annotationRef, as written, or null when it has
    /// none or the run holds anything outside the main namespace.
    static String annotationRun(String raw) {
        int ref = raw.indexOf("<w:annotationRef");
        if (ref < 0) {
            return null;
        }
        int start = Math.max(raw.lastIndexOf("<w:r>", ref), raw.lastIndexOf("<w:r ", ref));
        int end = raw.indexOf("</w:r>", ref);
        if (start < 0 || end < 0 || raw.lastIndexOf("</w:r>", ref) > start) {
            return null;
        }
        String run = raw.substring(start, end + 6);
        return mainNamespaceOnly(run) ? run : null;
    }

    // the blocks of each comment whose markup commentBody could not keep, by model comment id
    private final Map<String, List<Block>> commentBlocks = new HashMap<String, List<Block>>();

    /// The paragraphs of a `w:comment` element without their paragraph and text ids, or null
    /// when they hold anything a writer could not repeat as they are: another namespace, a
    /// table (whose paragraphs would take the comment's id), or nothing.
    static String commentBody(String raw) {
        int open = raw.indexOf('>');
        int close = raw.lastIndexOf("</w:comment>");
        if (open < 0 || close <= open || raw.charAt(open - 1) == '/') {
            return null;
        }
        String inner = raw.substring(open + 1, close);
        StringBuilder b = new StringBuilder(inner.length());
        int i = 0;
        while (true) {
            int a = inner.indexOf(" w14:", i);
            if (a < 0) {
                b.append(inner.substring(i));
                break;
            }
            int q1 = inner.indexOf('"', a);
            int q2 = q1 < 0 ? -1 : inner.indexOf('"', q1 + 1);
            String attr = inner.substring(a + 5, q1 < 0 ? a + 5 : q1);
            if (q2 < 0 || !("paraId=".equals(attr) || "textId=".equals(attr))) {
                return null;
            }
            b.append(inner.substring(i, a));
            i = q2 + 1;
        }
        String body = b.toString();
        // an indented part puts layout whitespace before the first paragraph and after the last
        int lead = 0;
        while (lead < body.length() && body.charAt(lead) <= ' ') {
            lead++;
        }
        int trail = body.length();
        while (trail > lead && body.charAt(trail - 1) <= ' ') {
            trail--;
        }
        body = body.substring(lead, trail);
        return body.startsWith("<w:p") && body.indexOf("<w:tbl") < 0 && wordOnly(body) ? body : null;
    }

    /// Comment ids by the paragraph id of their last paragraph, which commentsExtended names.
    private final Map<String, String> commentByPara = new HashMap<String, String>();

    private void readCommentParagraphs(String part) throws IOException {
        XmlScanner x = scanner(part);
        if (x == null) {
            return;
        }
        String current = null;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            if ("comment".equals(x.name)) {
                current = x.attr("id");
            } else if ("p".equals(x.name) && current != null) {
                String para = x.attr("w14:paraId");
                if (para != null) {
                    commentByPara.put(para, current);
                }
            }
        }
    }

    /// Resolved state and reply parents from `commentsExtended.xml`, by Word comment id.
    private Map<String, String[]> readCommentsExtended() throws IOException {
        Map<String, String[]> out = new HashMap<String, String[]>();
        String part = relPart("commentsExtended");
        XmlScanner x = part == null ? null : scanner(part);
        if (x == null) {
            return out;
        }
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && "commentEx".equals(x.name)) {
                String id = commentByPara.get(x.attr("paraId"));
                if (id != null) {
                    String parent = x.attr("paraIdParent");
                    String done = "1".equals(x.attr("done")) ? "1" : "";
                    out.put(id, new String[] {done, parent == null ? null : commentByPara.get(parent)});
                }
            }
        }
        return out;
    }

    private List<Comment> buildComments() throws IOException {
        Map<String, String[]> extended = readCommentsExtended();
        Map<String, String> durableIds = readCommentIds();
        Map<String, String> utcDates = readCommentDates();
        List<Comment> out = new ArrayList<Comment>();
        for (String id : commentOrder) {
            String[] data = commentData.get(id);
            String[] start = commentStarts.get(id);
            String[] end = commentEnds.get(id);
            if (start == null) {
                continue;
            }
            if (end == null) {
                end = start;
            }
            String[] ex = extended.get(id);
            out.add(new Comment("c" + id, data == null ? null : data[0], data == null ? null
                    : data[1], data == null ? null : data[2], ex != null && ex[0].length() > 0,
                    start[0], Integer.parseInt(start[1]), end[0], Integer.parseInt(end[1]),
                    ex == null || ex[1] == null ? null : "c" + ex[1]));
            Revision inserted = commentRevisions.get(id);
            if (inserted != null) {
                out.set(out.size() - 1, out.get(out.size() - 1).withRevision(inserted));
            }
            String durable = durableIds.get(id);
            if (durable != null) {
                out.set(out.size() - 1, out.get(out.size() - 1).withDurableId(durable,
                        utcDates.get(durable)));
            }
        }
        return out;
    }

    /// Whether a comment read so far starts or ends in the paragraph `id`.
    private boolean anchorsComment(String id) {
        for (String[] at : commentStarts.values()) {
            if (id.equals(at[0])) {
                return true;
            }
        }
        for (String[] at : commentEnds.values()) {
            if (id.equals(at[0])) {
                return true;
            }
        }
        return false;
    }

    /// Word's durable comment ids from `commentsIds.xml`, by Word comment id.
    private Map<String, String> readCommentIds() throws IOException {
        Map<String, String> out = new HashMap<String, String>();
        String part = relPart("commentsIds");
        XmlScanner x = part == null ? null : scanner(part);
        if (x == null) {
            return out;
        }
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && "commentId".equals(x.name)) {
                String id = commentByPara.get(x.attr("paraId"));
                String durable = x.attr("durableId");
                if (id != null && durable != null && durable.length() > 0) {
                    out.put(id, durable);
                }
            }
        }
        return out;
    }

    /// The UTC dates from `commentsExtensible.xml`, by durable id.
    private Map<String, String> readCommentDates() throws IOException {
        Map<String, String> out = new HashMap<String, String>();
        String part = relPart("commentsExtensible");
        XmlScanner x = part == null ? null : scanner(part);
        if (x == null) {
            return out;
        }
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && "commentExtensible".equals(x.name)) {
                String durable = x.attr("durableId");
                String date = x.attr("dateUtc");
                if (durable != null && date != null) {
                    out.put(durable, date);
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ block content

    /// Reads block content up to the end of the current element.
    private void content(XmlScanner x, List<Block> out, boolean body) throws IOException {
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if ("p".equals(n)) {
                sectionPending = false;
                paragraph(x, out);
                if (sectionPending && body) {
                    sectionPending = false;
                    Block last = out.isEmpty() ? null : out.get(out.size() - 1);
                    Paragraph mark = null;
                    if (last instanceof Paragraph && ((Paragraph) last).text.length() == 0
                            && !anchorsComment(last.id())) {
                        // the empty paragraph that only carried the section's properties;
                        // one a comment is anchored in stays, or the comment loses its place.
                        // Its formatting rides on the break, so the save formats the paragraph
                        // that holds the properties as the source did
                        out.remove(out.size() - 1);
                        mark = (Paragraph) last;
                    }
                    SectionBreak br = new SectionBreak(ids.next('p'), null, true);
                    out.add(mark == null ? br : br.withSectionMark(mark));
                }
            } else if ("tbl".equals(n)) {
                Table t = table(x);
                if (t != null) {
                    out.add(t);
                }
            } else if ("sdt".equals(n)) {
                blockSdt(x, out, body, inMainBody || keptPart != null);
            } else if ("sdtContent".equals(n) || "customXml".equals(n)
                    || "ins".equals(n) || "moveTo".equals(n)) {
                content(x, out, body);
            } else if ("altChunk".equals(n) && inMainBody) {
                altChunk(x, out);
            } else if ("sectPr".equals(n) && body) {
                section(x);
            } else if ("permStart".equals(n) || "permEnd".equals(n) || isRangeMark(n)) {
                blockPermission(x, out);
            } else if ("bookmarkStart".equals(n)) {
                // a bookmark between blocks marks a point: it goes on the paragraph that follows
                String name = x.attr("name");
                if (name != null && blockBookmarks.size() < MAX_BLOCK_BOOKMARKS) {
                    bookmarkId(name, x.attr("id"));
                    blockBookmarks.add(name);
                }
                x.skipElement();
            } else {
                x.skipElement();
            }
        }
        flushPermissions(out);
        if (!blockBookmarks.isEmpty()) {
            // none followed: the last paragraph of this content takes them
            for (int i = out.size() - 1; i >= 0; i--) {
                if (out.get(i) instanceof Paragraph) {
                    Paragraph last = (Paragraph) out.get(i);
                    List<String> names = new ArrayList<String>(last.bookmarks);
                    names.addAll(blockBookmarks);
                    blockBookmarks.clear();
                    out.set(i, last.withBookmarks(names));
                    break;
                }
            }
        }
    }

    private static String escapeAttr(String v) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '&') {
                b.append("&amp;");
            } else if (c == '<') {
                b.append("&lt;");
            } else if (c == '"') {
                b.append("&quot;");
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /// True for the start or end of a custom XML range (`w:customXmlInsRangeStart`, the
    /// tracked move, deletion and insertion of custom XML markup): empty marks carried with a
    /// paragraph the way editing permission marks are.
    static boolean isRangeMark(String n) {
        return n.startsWith("customXml") && (n.endsWith("RangeStart") || n.endsWith("RangeEnd"));
    }

    /// A custom XML range mark as the source wrote it, for the writer to repeat; null when it
    /// is not a plain empty element in the main namespace. The element is consumed.
    private static String rangeTag(XmlScanner x) throws IOException {
        String raw = x.rawElement();
        return raw.startsWith("<w:") && raw.indexOf("xmlns") < 0 && raw.indexOf("<", 1) < 0
                && raw.endsWith("/>") ? raw : null;
    }

    /// Editing permission marks read between blocks, waiting for the paragraph they go before.
    private final List<String> blockPerms = new ArrayList<String>();

    /// A `w:permStart` or `w:permEnd` as the writer writes it back, with every attribute the
    /// schema gives it; the element is consumed.
    private static String permissionTag(XmlScanner x) throws IOException {
        StringBuilder b = new StringBuilder("<w:").append(x.name);
        String[] attrs = {"id", "edGrp", "ed", "colFirst", "colLast", "displacedByCustomXml"};
        for (String a : attrs) {
            String v = x.attr(a);
            if (v != null) {
                b.append(" w:").append(a).append("=\"");
                for (int i = 0; i < v.length(); i++) {
                    char c = v.charAt(i);
                    if (c == '&') {
                        b.append("&amp;");
                    } else if (c == '<') {
                        b.append("&lt;");
                    } else if (c == '"') {
                        b.append("&quot;");
                    } else {
                        b.append(c);
                    }
                }
                b.append('"');
            }
        }
        x.skipElement();
        return b.append("/>").toString();
    }

    /// A permission mark between blocks: an end closes on the last paragraph of `before`
    /// when there is one, anything else waits for the paragraph that follows.
    private void blockPermission(XmlScanner x, List<Block> before) throws IOException {
        boolean end = x.name.endsWith("End");
        String tag = isRangeMark(x.name) ? rangeTag(x) : permissionTag(x);
        if (tag == null || blockPerms.size() >= MAX_BLOCK_BOOKMARKS) {
            return;
        }
        if (end && before != null && blockPerms.isEmpty()) {
            for (int i = before.size() - 1; i >= 0; i--) {
                if (before.get(i) instanceof Paragraph) {
                    Paragraph last = (Paragraph) before.get(i);
                    List<String> after = new ArrayList<String>(last.permAfter);
                    after.add(tag);
                    before.set(i, last.withPermissions(last.permBefore, after));
                    return;
                }
            }
        }
        blockPerms.add(tag);
    }

    /// Puts permission marks no paragraph followed after the last paragraph of `out`.
    private void flushPermissions(List<Block> out) {
        if (blockPerms.isEmpty()) {
            return;
        }
        for (int i = out.size() - 1; i >= 0; i--) {
            if (out.get(i) instanceof Paragraph) {
                Paragraph last = (Paragraph) out.get(i);
                List<String> after = new ArrayList<String>(last.permAfter);
                after.addAll(blockPerms);
                blockPerms.clear();
                out.set(i, last.withPermissions(last.permBefore, after));
                return;
            }
        }
    }

    /// Bookmarks read between blocks, waiting for the paragraph they go on.
    private final List<String> blockBookmarks = new ArrayList<String>();
    private static final int MAX_BLOCK_BOOKMARKS = 10000;

    /// A `w:sectPr` child as the source wrote it, for the writer to repeat while the section is
    /// unedited; null when it is in another namespace than the main one. Consumes the element.
    private static String keptSectionChild(XmlScanner x) throws IOException {
        String raw = x.rawElement();
        return raw.startsWith("<w:") && raw.indexOf("xmlns") < 0 && raw.indexOf("<", 1) < 0
                ? raw : null;
    }

    private void section(XmlScanner x) throws IOException {
        float w = 595.28f;
        float h = 841.89f;
        float top = 72;
        float right = 72;
        float bottom = 72;
        float left = 72;
        int columns = 1;
        float gap = 36;
        boolean newPage = true;
        String[] refs = new String[6];
        boolean title = false;
        float borderWidth = 0;
        int borderColor = 0;
        int numberFormat = PageSpec.NUMBER_DECIMAL;
        int numberStart = 1;
        float headerAt = -1;
        float footerAt = -1;
        int lineNumbers = 0;
        int gridLines = 0;
        float gridPitch = 0;
        int valign = PageSpec.VALIGN_TOP;
        boolean sectionRtl = false;
        boolean rtlGutter = false;
        String typeXml = null;
        String pgNumTypeXml = null;
        String formProtXml = null;
        String pgBordersXml = null;
        String colsXml = null;
        String paperSrcXml = null;
        String noEndnoteXml = null;
        String footnoteColumnsXml = null;
        String sectPrChangeXml = null;
        NoteNumbering sectionFootnotes = null;
        NoteNumbering sectionEndnotes = null;
        for (int e = x.next(); e != XmlScanner.END && e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if ("pgSz".equals(n)) {
                w = twips(x.attr("w"), w);
                h = twips(x.attr("h"), h);
            } else if ("pgMar".equals(n)) {
                top = Math.abs(twips(x.attr("top"), top));
                right = twips(x.attr("right"), right);
                bottom = Math.abs(twips(x.attr("bottom"), bottom));
                left = twips(x.attr("left"), left);
                headerAt = twips(x.attr("header"), -1);
                footerAt = twips(x.attr("footer"), -1);
            } else if ("vAlign".equals(n)) {
                // justified pages are read as centred: the body is set between the margins either way
                String va = x.attr("val");
                valign = "bottom".equals(va) ? PageSpec.VALIGN_BOTTOM
                        : "center".equals(va) || "both".equals(va) ? PageSpec.VALIGN_CENTER : PageSpec.VALIGN_TOP;
            } else if ("docGrid".equals(n)) {
                String type = x.attr("type");
                if ("lines".equals(type) || "linesAndChars".equals(type) || "snapToChars".equals(type)) {
                    gridLines = x.intAttr("linePitch", 0);
                }
                if ("linesAndChars".equals(type) || "snapToChars".equals(type)) {
                    gridPitch = 11 + x.intAttr("charSpace", 0) / 4096f;
                }
            } else if ("lnNumType".equals(n)) {
                lineNumbers = x.intAttr("countBy", 1);
            } else if ("bidi".equals(n)) {
                sectionRtl = onOff(x);
            } else if ("rtlGutter".equals(n)) {
                rtlGutter = onOff(x);
            } else if ("cols".equals(n)) {
                columns = x.intAttr("num", 1);
                gap = twips(x.attr("space"), 36);
                if ("0".equals(x.attr("equalWidth")) || "false".equals(x.attr("equalWidth"))) {
                    // columns of their own widths: the model holds a count and one gap, so the
                    // widths go back as written while the section is not edited
                    String raw = x.rawElement();
                    int count = 0;
                    for (int at = raw.indexOf("<w:col "); at >= 0; at = raw.indexOf("<w:col ", at + 1)) {
                        count++;
                    }
                    if (count > 0) {
                        columns = count;
                    }
                    colsXml = raw.startsWith("<w:") && raw.indexOf("xmlns") < 0 ? raw : null;
                    continue;
                }
            } else if ("type".equals(n)) {
                newPage = !"continuous".equals(x.attr("val"));
                typeXml = keptSectionChild(x);
                continue;
            } else if ("footnotePr".equals(n)) {
                sectionFootnotes = notePr(x, false);
                continue;
            } else if ("endnotePr".equals(n)) {
                sectionEndnotes = notePr(x, true);
                continue;
            } else if ("paperSrc".equals(n)) {
                // the printer trays: nothing in the model stands for them
                paperSrcXml = keptSectionChild(x);
                continue;
            } else if ("noEndnote".equals(n)) {
                noEndnoteXml = keptSectionChild(x);
                continue;
            } else if ("footnoteColumns".equals(n)) {
                // Word 2013's column count for the section's footnotes
                String raw = x.rawElement();
                footnoteColumnsXml = raw.startsWith("<w15:footnoteColumns ") && raw.indexOf("xmlns") < 0
                        && raw.indexOf('<', 1) < 0 ? raw : null;
                continue;
            } else if ("sectPrChange".equals(n)) {
                // the tracked change of the section's properties, the former ones inside it
                String raw = x.rawElement();
                sectPrChangeXml = raw.startsWith("<w:sectPrChange ") && raw.indexOf("xmlns") < 0
                        ? raw : null;
                continue;
            } else if ("formProt".equals(n)) {
                // whether the section's form fields are protected: nothing in the model stands for it
                formProtXml = keptSectionChild(x);
                continue;
            } else if ("titlePg".equals(n)) {
                title = onOff(x);
            } else if ("pgNumType".equals(n)) {
                numberFormat = numberFormat(x.attr("fmt"));
                numberStart = x.intAttr("start", 1);
                pgNumTypeXml = keptSectionChild(x);
                continue;
            } else if ("pgBorders".equals(n)) {
                // the model has one box: the top edge speaks for all four. The element itself
                // is kept as read, so the other sides and their spacing are written back
                String raw = x.rawElement();
                if (raw.startsWith("<w:pgBorders") && raw.indexOf("xmlns") < 0) {
                    pgBordersXml = raw;
                }
                XmlScanner y = new XmlScanner(new ByteArrayInputStream(raw.getBytes("UTF-8")));
                if (y.next() != XmlScanner.START) {
                    continue;
                }
                for (int b = y.next(); b != XmlScanner.END && b != XmlScanner.EOF; b = y.next()) {
                    if (b == XmlScanner.START) {
                        if ("top".equals(y.name) && !"none".equals(y.attr("val"))
                                && !"nil".equals(y.attr("val"))) {
                            borderWidth = y.intAttr("sz", 4) / 8f;
                            String bc = y.attr("color");
                            borderColor = bc == null || "auto".equals(bc) ? 0 : hex(bc, 0);
                            int themed = themeRgb(y, "themeColor", "themeTint", "themeShade");
                            if (themed >= 0) {
                                borderColor = themed;
                            }
                        }
                        y.skipElement();
                    }
                }
                continue;
            } else if ("headerReference".equals(n) || "footerReference".equals(n)) {
                String[] rel = rels.get(x.attr("id"));
                String type = x.attr("type");
                int slot = ("footerReference".equals(n) ? 3 : 0)
                        + ("first".equals(type) ? 1 : "even".equals(type) ? 2 : 0);
                if (rel != null) {
                    refs[slot] = rel[1];
                }
            }
            x.skipElement();
        }
        PageSpec spec = page;
        try {
            spec = new PageSpec(w, h, top, right, bottom, left).withColumns(columns, gap)
                    .withPageColor(background).withBorder(borderWidth, borderColor)
                    .withNumbering(numberFormat, numberStart)
                    .withHeaderDistance(headerAt, footerAt).withLineNumbers(lineNumbers)
                    .withVerticalAlign(valign);
            if (sectionRtl) {
                spec = spec.withTextFlags(spec.textFlags | PageSpec.RTL);
            }
            if (rtlGutter) {
                spec = spec.withTextFlags(spec.textFlags | PageSpec.RTL_GUTTER);
            }
            if (sectionFootnotes != null || sectionEndnotes != null) {
                spec = spec.withNoteNumbering(sectionFootnotes, sectionEndnotes);
            }
            spec = spec.withGrid(gridLines > 0 ? Math.round(spec.contentHeight() * 20 / gridLines) : 0,
                    gridPitch > 0.5f ? Math.round(spec.contentWidth() / gridPitch) : 0);
        } catch (IllegalArgumentException ignored) {
            // margins that leave no room: keep the previous geometry
        }
        if (spec != null && spec != page) { // NOPMD CompareObjectsWithEquals - built here
            spec.typeXml = typeXml;
            spec.pgNumTypeXml = pgNumTypeXml;
            spec.formProtXml = formProtXml;
            spec.paperSrcXml = paperSrcXml;
            spec.noEndnoteXml = noEndnoteXml;
            spec.footnoteColumnsXml = footnoteColumnsXml;
            spec.sectPrChangeXml = sectPrChangeXml;
            spec.pgBordersXml = pgBordersXml;
            spec.colsXml = colsXml;
        }
        page = spec;
        sectionPages.add(spec == null ? PageSpec.A4 : spec);
        sectionNewPage.add(Boolean.valueOf(newPage));
        boolean any = false;
        for (String r : refs) {
            any |= r != null;
        }
        // a title page is the section's own even with no reference: its first page shows no
        // header, and the save has to say so
        sectionParts.add(any || title ? refs : null);
        sectionTitle.add(Boolean.valueOf(title));
    }

    /// A cell's text direction from `w:textDirection`, in the current and the transitional
    /// spellings.
    static int cellDirection(String v) {
        if ("tbRl".equals(v) || "tbRlV".equals(v) || "tb".equals(v) || "tbV".equals(v)) {
            return Table.CellFormat.TOP_TO_BOTTOM;
        }
        if ("btLr".equals(v) || "lr".equals(v)) {
            return Table.CellFormat.BOTTOM_TO_TOP;
        }
        return Table.CellFormat.HORIZONTAL;
    }

    private static float twips(String v, float fallback) {
        if (v == null) {
            return fallback;
        }
        try {
            return (float) (Double.parseDouble(v) / 20);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // ------------------------------------------------------------------ paragraphs

    /// What a paragraph's runs need while they are being read.
    static final class ParaState {
        final String id;
        final RichText.Builder text = new RichText.Builder();
        Props base;
        String link = "";
        // the smart tags the runs being read sit in; see TextStyle.wrap
        String wrap = "";
        Revision revision;
        // the name of the move range most recently opened, paired with the moved runs inside it
        String moveName;
        boolean columnBreak;
        final List<String> bookmarks = new ArrayList<String>();
        final List<String> permBefore = new ArrayList<String>();
        final List<String> permAfter = new ArrayList<String>();
        int fieldDepth;
        boolean fieldResult;
        boolean fieldAbandoned;
        boolean fieldLocked;
        // the field being emitted came from w:fldSimple
        boolean fieldSimple;
        /// The open field's form field data as written, or null.
        String formData;
        final StringBuilder instr = new StringBuilder(); //NOPMD AvoidStringBufferField - one paragraph text, reset per paragraph
        RichText.Builder result;
        TextStyle fieldStyle;
        TextStyle fieldMarkStyle;
        TextStyle fieldCodeStyle;
        // the open field's code runs after its begin run, as read, while it may run past the
        // paragraph; null when the runs cannot be kept
        StringBuilder codeXml; //NOPMD AvoidStringBufferField - one field code, reset per field
        // the open field's begin run held nothing after its field character
        boolean beginRunClean;
        /// Whether the open field's begin character was itself tracked as deleted.
        boolean fieldBeginDeleted;
        // the code runs of the open field as read, tracked insertions and deletions around
        // them included, or null once the code holds anything they cannot be written back as
        StringBuilder trackedCode; //NOPMD AvoidStringBufferField - one field code, reset per field
        /// Whether the open field's code had a tracked insertion or deletion in it.
        boolean codeTracked;
        ParaState(String id) {
            this.id = id;
        }

        void append(String s, TextStyle given) {
            TextStyle style = wrap.length() > 0 ? given.withWrap(wrap) : given;
            if (fieldDepth > 0 && !fieldAbandoned) {
                if (fieldResult && result != null) {
                    if (fieldStyle == null) {
                        fieldStyle = style;
                    }
                    result.append(s, style);
                }
                return;
            }
            text.append(s, style);
        }

        void append(Inline o, TextStyle given) {
            TextStyle style = wrap.length() > 0 ? given.withWrap(wrap) : given;
            if (fieldDepth > 0 && !fieldAbandoned) {
                if (fieldResult && result != null) {
                    result.append(o, style);
                }
                return;
            }
            text.append(o, style);
        }
    }

    private RichText pendingDropCap;
    private int pendingDropLines;
    private boolean pendingDropMargin;

    private void paragraph(XmlScanner x, List<Block> out) throws IOException {
        Para direct = new Para();
        String styleId = null;
        ParaState st = new ParaState(ids.next('p'));
        st.bookmarks.addAll(blockBookmarks);
        blockBookmarks.clear();
        st.permBefore.addAll(blockPerms);
        blockPerms.clear();
        boolean propsDone = false;
        boolean ownProps = false;
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("pPr".equals(x.name)) {
                ownProps = true;
                String[] sid = new String[1];
                paraProps(x, direct, sid);
                styleId = sid[0];
                continue;
            }
            if (!propsDone) {
                propsDone = true;
                st.base = paragraphBase(styleId);
            }
            inline(x, st);
        }
        if (!propsDone) {
            st.base = paragraphBase(styleId);
        }
        if (codeCarry != null && carryOwner != st) { //NOPMD CompareObjectsWithEquals - the same paragraph
            // the code did not reach its separator in the next paragraph: read its runs
            // as any others, and the span is never written
            replayCarry(st);
        }
        if (st.fieldDepth > 0 && st.result == null && st.codeXml != null && st.beginRunClean
                && !st.fieldAbandoned && codeCarry == null && !fieldEndDue) {
            // a field whose code runs on into the next paragraph (an IF whose condition
            // ends there): the begin carries the code runs read here, and the next
            // paragraph's runs up to the separator are carried as read
            carrySpan = new FieldMark.Span();
            st.text.append(new FieldMark(st.instr.toString().trim(), st.fieldLocked, st.formData,
                    st.codeXml.toString(), carrySpan, 0), st.fieldCodeStyle != null
                    ? st.fieldCodeStyle : style(st.base, st.link, st.revision));
            codeCarry = new StringBuilder();
            carryRaws.clear();
            carryDepth = st.fieldDepth;
            carryOwner = st;
            st.formData = null;
            st.fieldLocked = false;
        }
        if (st.fieldDepth > 0 && st.result != null) {
            // a field whose result runs past this paragraph: keep what it showed here, after
            // a mark carrying its code; the paragraph it ends in gets the end mark
            if (!st.fieldAbandoned) {
                st.text.append(new FieldMark(st.instr.toString().trim(), st.fieldLocked,
                        st.formData), st.fieldStyle != null ? st.fieldStyle
                        : st.fieldMarkStyle != null ? st.fieldMarkStyle
                        : style(st.base, st.link, st.revision));
                openFieldEnds = st.fieldDepth;
                fieldEndDue = true;
                st.formData = null;
                st.fieldLocked = false;
            }
            st.text.append(st.result.build());
            st.result = new RichText.Builder();
        }
        if (st.fieldDepth > 0) {
            st.fieldAbandoned = true;
            pendingField = st;
        }
        Para p = stylePara(styleId != null ? styleId : defaultParagraphStyle);
        p.overlay(direct);
        String list = Paragraph.NO_LIST;
        String listFormat = "";
        int level = p.level == null ? 0 : Math.max(0, Math.min(8, p.level.intValue()));
        int start = 0;
        if (p.numId != null && !"0".equals(p.numId)) {
            String abs = numToAbstract.get(p.numId);
            String[] formats = abs == null ? null : abstractFormats.get(abs);
            String fmt = formats == null ? null : formats[level];
            if (fmt != null) {
                list = "bullet".equals(fmt) ? Paragraph.BULLET : Paragraph.NUMBERED;
                String[] texts = abstractTexts.get(abs);
                listFormat = listFormat(list, fmt, texts == null ? null : texts[level], level);
                if (Paragraph.NUMBERED.equals(list) && multilevel(texts)) {
                    listFormat = Paragraph.FORMAT_MULTILEVEL;
                }
                if (Paragraph.NUMBERED.equals(list)) {
                    int[] over = numOverrides.get(p.numId);
                    boolean firstNum = seenNums.add(p.numId + ":" + level);
                    if (over != null && over[level] > 0 && firstNum) {
                        start = over[level];
                    } else if (abs != null && seenAbstracts.add(abs + ":" + level)) {
                        int[] starts = abstractStarts.get(abs);
                        int s = starts == null ? 1 : starts[level];
                        start = s > 1 ? s : 0;
                    }
                }
            }
        }
        String style = styleName(styleId != null ? styleId : defaultParagraphStyle);
        RichText built = st.text.build();
        if (built.length() == 1 && built.objectAt(0) instanceof Picture
                && Paragraph.NO_LIST.equals(list) && (built.runStyle(0).link == null || built.runStyle(0).link.length() == 0)
                && built.runStyle(0).revision == null && st.bookmarks.isEmpty()
                && st.permBefore.isEmpty() && st.permAfter.isEmpty()
                && direct.markup == null && direct.frame == null && !ownProps && built.runStyle(0).markup.length() == 0) {
            // a paragraph with properties of its own (a style, alignment, indents, the run's
            // language) stays a paragraph: a picture block writes none of them back
            // a picture block holds no bookmark or paragraph markup the model does not hold, so
            // such a picture stays a paragraph that holds it (bookmarks moved to a paragraph
            // that follows had nowhere to go after the last one of a part)
            out.add((Picture) built.objectAt(0));
            return;
        }
        if (p.dropCap != null && direct.dropCap != null && built.length() > 0 && built.length() <= 2) {
            blockBookmarks.addAll(0, st.bookmarks);
            blockPerms.addAll(0, st.permAfter);
            blockPerms.addAll(0, st.permBefore);
            // Word's drop cap frame: the letter joins the paragraph that follows
            pendingDropCap = built;
            pendingDropLines = p.dropCap.intValue();
            pendingDropMargin = p.dropCapMargin != null && p.dropCapMargin.booleanValue();
            return;
        }
        if (direct.frame != null) {
            direct.markup = direct.markup == null ? direct.frame : direct.markup + direct.frame;
        }
        int dropLines = 0;
        boolean dropMargin = false;
        if (pendingDropCap != null) {
            RichText.Builder joined = new RichText.Builder();
            joined.append(pendingDropCap);
            joined.append(built);
            built = joined.build();
            dropLines = pendingDropLines;
            dropMargin = pendingDropMargin;
            pendingDropCap = null;
        }
        Paragraph made = makeParagraph(st, p, direct, style, list, level, start, listFormat, built,
                dropLines, dropMargin);
        Paragraph before = null;
        if (direct.change != null) {
            // what rejecting the change restores: the paragraph built again from the properties
            // the record says it had, its list too. The list is resolved without counting: the
            // numbering counters advance as the document is read, so the old list continues
            // where it stands (start 0) rather than claiming a first-of-list start
            Para oldDirect = new Para();
            String[] oldSid = new String[1];
            if (changeProps(direct.change, "pPr", oldDirect, oldSid, null)) {
                String oldId = oldSid[0] != null ? oldSid[0] : defaultParagraphStyle;
                Para old = stylePara(oldId);
                old.overlay(oldDirect);
                String oldList = list;
                String oldFormat = listFormat;
                int oldLevel = level;
                int oldStart = start;
                int ol = old.level == null ? 0 : Math.max(0, Math.min(8, old.level.intValue()));
                boolean sameList = old.numId == null ? p.numId == null
                        : old.numId.equals(p.numId) && ol == level;
                if (!sameList) {
                    oldList = Paragraph.NO_LIST;
                    oldFormat = "";
                    oldLevel = ol;
                    oldStart = 0;
                    String abs = old.numId == null || "0".equals(old.numId) ? null
                            : numToAbstract.get(old.numId);
                    String[] formats = abs == null ? null : abstractFormats.get(abs);
                    String fmt = formats == null ? null : formats[ol];
                    if (fmt != null) {
                        oldList = "bullet".equals(fmt) ? Paragraph.BULLET : Paragraph.NUMBERED;
                        String[] texts = abstractTexts.get(abs);
                        oldFormat = listFormat(oldList, fmt, texts == null ? null : texts[ol], ol);
                        if (Paragraph.NUMBERED.equals(oldList) && multilevel(texts)) {
                            oldFormat = Paragraph.FORMAT_MULTILEVEL;
                        }
                    }
                }
                before = makeParagraph(st, old, oldDirect, styleName(oldId), oldList,
                        oldLevel, oldStart, oldFormat, built, dropLines, dropMargin);
            }
        }
        out.add(made.withFormatChange(direct.change, before));
    }

    /// The paragraph that `p` (the resolved properties) and `direct` (those stated on it) make.
    private Paragraph makeParagraph(ParaState st, Para p, Para direct, String style, String list,
            int level, int start, String listFormat, RichText built, int dropLines,
            boolean dropMargin) {
        return new Paragraph(st.id, style, p.align == null ? Paragraph.LEFT : p.align, list,
                level, start, p.before == null ? 0 : p.before.floatValue(),
                p.after == null ? 0 : p.after.floatValue(),
                p.indent == null ? 0 : Math.max(0, p.indent.floatValue()),
                p.spacing == null ? 1 : p.spacing.floatValue(),
                p.pageBreak != null && p.pageBreak.booleanValue(),
                p.keepNext != null && p.keepNext.booleanValue(), built)
                .withIndents(p.indent == null ? 0 : Math.max(0, p.indent.floatValue()),
                        p.firstLine == null ? 0 : p.firstLine.floatValue(),
                        p.rightIndent == null ? 0 : Math.max(0, p.rightIndent.floatValue()))
                .withTabs(p.tabs).withListFormat(listFormat)
                .withKeepLines(p.keepLines != null && p.keepLines.booleanValue())
                .withWidowControl(p.widow != null ? p.widow.booleanValue()
                        : defaultWidow == null || defaultWidow.booleanValue())
                .withColumnBreak(st.columnBreak).withBookmarks(st.bookmarks).withPermissions(st.permBefore, st.permAfter)
                .withDropCap(dropLines, dropMargin)
                .withDirection(p.rtl == null ? Paragraph.DIRECTION_INHERIT
                        : p.rtl.booleanValue() ? Paragraph.DIRECTION_RTL : Paragraph.DIRECTION_LTR)
                .withShading(p.shading == null ? -1 : p.shading.intValue())
                .withBorders(p.border == null ? 0 : p.border[0], p.border == null ? 0 : p.border[1],
                        p.border == null ? 0.5f : p.border[2] / 8f)
                .withOutlineLevel(p.outline != null && p.outline.intValue() >= 0 && p.outline.intValue() < 9
                        && !style.startsWith("Heading") ? p.outline.intValue() + 1 : 0)
                .withSourceProps(directMarkup(direct, style),
                        // a numbering stated on a paragraph that shows none (numId 0, which
                        // cancels its style's list, or a level formatted "none") is kept too
                        Paragraph.NO_LIST.equals(list) && direct.numId == null ? ""
                                : p.numId + '|' + list + '|'
                                + listFormat + '|' + level + '|' + start)
                .withStatedIndent((direct.indent != null ? Paragraph.STATED_LEFT : 0)
                        | (direct.rightIndent != null ? Paragraph.STATED_RIGHT : 0)
                        | (direct.firstLine != null ? Paragraph.STATED_FIRST : 0));
    }

    /// Reads the properties a tracked formatting change's markup says an element had before,
    /// the `pPr` or `rPr` inside the record, into `para` or `props`. False when the record has
    /// none.
    private boolean changeProps(String change, String inner, Para para, String[] styleId,
            Props props) {
        try {
            XmlScanner x = new XmlScanner(new ByteArrayInputStream(change.getBytes("UTF-8")));
            for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
                if (e == XmlScanner.START && inner.equals(x.name)) {
                    if (para != null) {
                        paraProps(x, para, styleId);
                    } else {
                        styleId[0] = runPropsWithStyle(x, props);
                    }
                    return true;
                }
            }
        } catch (IOException err) {
            return false;
        }
        return false;
    }

    /// Whether an element only wraps rows of a table, or cells of a row: a content control or
    /// its content, or custom XML. The wrapper itself is not kept; its rows and cells are.
    private static boolean rowWrapper(String name) {
        return "sdt".equals(name) || "sdtContent".equals(name) || "customXml".equals(name);
    }

    // A definition whose levels show their parents' numbers, as 1.2, is a multilevel list at
    // every level, the first included.
    private static boolean multilevel(String[] texts) {
        if (texts == null) {
            return false;
        }
        for (String t : texts) {
            if (t != null && t.indexOf('%') != t.lastIndexOf('%')) {
                return true;
            }
        }
        return false;
    }

    // The format a paragraph's list level defines, when it is not the default for the level.
    private static String listFormat(String list, String fmt, String text, int level) {
        if (Paragraph.BULLET.equals(list)) {
            String[] defaults = {"\u2022", "o", "\u25aa"};
            if (text == null || text.length() != 1 || text.equals(defaults[level % 3])) {
                return "";
            }
            char c = text.charAt(0);
            // a Symbol or Wingdings glyph means nothing without its font
            return c >= 0xf000 && c <= 0xf0ff ? "" : text;
        }
        if (text != null && text.indexOf('%') != text.lastIndexOf('%')) {
            return Paragraph.FORMAT_MULTILEVEL;
        }
        String[] defaults = {"decimal", "lowerLetter", "lowerRoman"};
        if (fmt.equals(defaults[level % 3])) {
            return "";
        }
        if (Paragraph.FORMAT_DECIMAL.equals(fmt) || Paragraph.FORMAT_LOWER_LETTER.equals(fmt)
                || Paragraph.FORMAT_UPPER_LETTER.equals(fmt) || Paragraph.FORMAT_LOWER_ROMAN.equals(fmt)
                || Paragraph.FORMAT_UPPER_ROMAN.equals(fmt) || Paragraph.FORMAT_NONE.equals(fmt)) {
            return fmt;
        }
        return "";
    }

    /// A field still open when its paragraph ended; its result continues as ordinary text.
    private ParaState pendingField;

    // the runs of the paragraph after one whose field code runs past it, kept as read until
    // the field's separator; null when no such code is open. See FieldMark.Span
    private StringBuilder codeCarry; //NOPMD AvoidStringBufferField - one field code at a time
    // the same runs as raw XML, read as any others when the span cannot be kept
    private final List<String> carryRaws = new ArrayList<String>();
    // the depth of fields open in the carried code
    private int carryDepth;
    // the paragraph whose field code is carried
    private ParaState carryOwner;
    // the span being carried, and the one whose end mark is due
    private FieldMark.Span carrySpan;
    private FieldMark.Span endSpan;
    // the ends still to come of a field whose begin mark an earlier paragraph took (see
    // FieldMark), counting the fields nested in it that were open there too
    private int openFieldEnds;
    // whether the end mark of that field is still to be written
    private boolean fieldEndDue;

    private Props paragraphBase(String styleId) {
        Props base = defaults.copy();
        base.overlay(styleRun(styleId != null ? styleId : defaultParagraphStyle));
        return base;
    }

    private void paraProps(XmlScanner x, Para p, String[] styleId) throws IOException {
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if ("pPrChange".equals(n) && styleId != null) {
                String raw = x.rawElement();
                p.change = changeMarkup(raw);
                continue;
            }
            if ("pStyle".equals(n) && styleId != null) {
                styleId[0] = x.attr("val");
                // A paragraph that names the default style outright says so again on save: the
                // writer leaves the default unnamed, and the reference was in the file.
                // Its id is kept as the file spelled it ("style0" names Normal in some writers).
                if (styleId[0] != null && (styleId[0].equals(defaultParagraphStyle)
                        || "Normal".equals(styleName(styleId[0])))) {
                    String ref = DocxWriter.PSTYLE_OPEN + attrEsc(styleId[0]) + "\"/>";
                    p.markup = p.markup == null ? ref : p.markup + ref;
                }
            } else if ("framePr".equals(n)) {
                String dc = x.attr("dropCap");
                if ("drop".equals(dc) || "margin".equals(dc)) {
                    int lines = 3;
                    try {
                        lines = Integer.parseInt(x.attr("lines"));
                    } catch (NumberFormatException ignored) {
                        // Word's default of three lines
                    }
                    p.dropCap = Integer.valueOf(lines);
                    p.dropCapMargin = Boolean.valueOf("margin".equals(dc));
                }
                if (styleId != null) {
                    // a text frame (or a drop cap whose frame does not join the paragraph
                    // that follows) has no place in the model; the file's own frame is kept
                    String raw = x.rawElement();
                    if (mainNamespaceOnly(raw)) {
                        p.frame = raw;
                    }
                    continue;
                }
            } else if ("jc".equals(n)) {
                String v = x.attr("val");
                p.align = "center".equals(v) ? Paragraph.CENTER : "right".equals(v)
                        || "end".equals(v) ? Paragraph.RIGHT : "both".equals(v)
                        ? Paragraph.JUSTIFY : "distribute".equals(v) ? Paragraph.DISTRIBUTE : Paragraph.LEFT;
                if (styleId != null && v != null && Paragraph.LEFT.equals(p.align)) {
                    // the writer leaves left alignment unsaid; the file said it (perhaps over a
                    // style that centers), so a save says it again as the file did
                    String ref = DocxWriter.JC_OPEN + attrEsc(v) + "\"/>";
                    p.markup = p.markup == null ? ref : p.markup + ref;
                }
            } else if ("spacing".equals(n)) {
                if (x.attr("before") != null) {
                    p.before = Float.valueOf(twips(x.attr("before"), 0));
                }
                if (x.attr("after") != null) {
                    p.after = Float.valueOf(twips(x.attr("after"), 0));
                }
                String line = x.attr("line");
                String rule = x.attr("lineRule");
                if (line != null && (rule == null || "auto".equals(rule))) {
                    float v = Math.round(twips(line, 240) * 2000 / 240) / 100f;
                    if (v > 0 && v < 10) {
                        p.spacing = Float.valueOf(v);
                    }
                }
            } else if ("ind".equals(n)) {
                String left = x.attr("left") != null ? x.attr("left") : x.attr("start");
                if (left != null) {
                    p.indent = Float.valueOf(twips(left, 0));
                }
                String rightInd = x.attr("right") != null ? x.attr("right") : x.attr("end");
                if (rightInd != null) {
                    p.rightIndent = Float.valueOf(twips(rightInd, 0));
                }
                if (x.attr("hanging") != null) {
                    p.firstLine = Float.valueOf(-twips(x.attr("hanging"), 0));
                } else if (x.attr("firstLine") != null) {
                    p.firstLine = Float.valueOf(twips(x.attr("firstLine"), 0));
                } else if (x.attr("first-line") != null) {
                    // Apple's writer (TextEdit, textutil) spells it this way, negative for a
                    // hanging indent
                    p.firstLine = Float.valueOf(twips(x.attr("first-line"), 0));
                }
            } else if ("pageBreakBefore".equals(n)) {
                p.pageBreak = Boolean.valueOf(onOff(x));
            } else if ("keepNext".equals(n)) {
                p.keepNext = Boolean.valueOf(onOff(x));
            } else if ("keepLines".equals(n)) {
                p.keepLines = Boolean.valueOf(onOff(x));
            } else if ("widowControl".equals(n)) {
                p.widow = Boolean.valueOf(onOff(x));
            } else if ("bidi".equals(n)) {
                p.rtl = Boolean.valueOf(onOff(x));
            } else if ("shd".equals(n)) {
                String fill = x.attr("fill");
                p.shading = Integer.valueOf(fill == null || "auto".equals(fill) ? -1 : hex(fill, -1));
                int themed = themeRgb(x, "themeFill", "themeFillTint", "themeFillShade");
                if (themed >= 0) {
                    p.shading = Integer.valueOf(themed);
                }
            } else if ("pBdr".equals(n)) {
                String raw = x.rawElement();
                XmlScanner bx = new XmlScanner(new ByteArrayInputStream(raw.getBytes("UTF-8")));
                bx.next();
                p.border = borders(bx);
                p.borderOff = p.border[0] == 0 && mainNamespaceOnly(raw) ? raw : null;
                continue;
            } else if ("outlineLvl".equals(n)) {
                p.outline = Integer.valueOf(x.intAttr("val", 9));
            } else if ("numPr".equals(n)) {
                paraProps(x, p, null);
                continue;
            } else if ("ilvl".equals(n)) {
                p.level = Integer.valueOf(x.intAttr("val", 0));
            } else if ("numId".equals(n)) {
                p.numId = x.attr("val");
            } else if ("sectPr".equals(n)) {
                section(x);
                sectionPending = true;
                continue;
            } else if ("tabs".equals(n)) {
                String raw = x.rawElement();
                XmlScanner tx = new XmlScanner(new ByteArrayInputStream(raw.getBytes("UTF-8")));
                tx.next();
                p.tabs = tabs(tx);
                if (p.tabs.isEmpty() && raw.indexOf("\"clear\"") >= 0 && mainNamespaceOnly(raw)) {
                    // stops that only clear the style's: the model holds no stop for them, and
                    // without the element the style's stops come back
                    p.markup = p.markup == null ? raw : p.markup + raw;
                }
                continue;
            } else if (in(n, UNMODELED_PARA)) {
                String raw = x.rawElement();
                if (mainNamespaceOnly(raw)) {
                    p.markup = p.markup == null ? raw : p.markup + raw;
                }
                continue;
            }
            x.skipElement();
        }
    }

    /// The paragraph's own source properties the model keeps as markup, plus a stated outline
    /// level the model does not stand for: one on a heading (whose level its style gives) or
    /// level 9, body text. Without it a save drops what the file says outright.
    private static String directMarkup(Para direct, String style) {
        String m = direct.markup == null ? "" : direct.markup;
        if (direct.outline != null) {
            int v = direct.outline.intValue();
            if (v < 0 || v >= 9 || style.startsWith("Heading")) {
                m = m + "<w:outlineLvl w:val=\"" + v + "\"/>";
            }
        }
        if (Boolean.FALSE.equals(direct.pageBreak)) {
            // an explicit "no page break" overrides a style that breaks (tdf148057's
            // Schedule-1Title); the model only says whether the paragraph breaks
            m = m + "<w:pageBreakBefore w:val=\"0\"/>";
        }
        // likewise an explicit "keep off" and a border stated as none (tdf157011): the model
        // only says whether the paragraph keeps or has one, and the writer drops these
        // again once the paragraph is given the property
        if (Boolean.FALSE.equals(direct.keepNext)) {
            m = m + "<w:keepNext w:val=\"0\"/>";
        }
        if (Boolean.FALSE.equals(direct.keepLines)) {
            m = m + "<w:keepLines w:val=\"0\"/>";
        }
        if (direct.borderOff != null) {
            m = m + direct.borderOff;
        }
        return m;
    }

    /// Paragraph properties nothing in the model stands for, kept as markup so a save writes
    /// them back: East Asian line breaking, hyphenation, spacing between like paragraphs, the
    /// paragraph mark's own run properties. Only names of the main namespace.
    private static final String[] UNMODELED_PARA = {"contextualSpacing", "suppressAutoHyphens",
        "kinsoku", "wordWrap", "overflowPunct", "topLinePunct", "autoSpaceDE", "autoSpaceDN",
        "adjustRightInd", "snapToGrid", "mirrorIndents", "suppressOverlap", "textDirection",
        "textAlignment", "textboxTightWrap", "suppressLineNumbers", "divId", "cnfStyle", "rPr"};

    /// Whether every prefixed name in `raw` is of the main namespace or `w14`, which are all
    /// the writer declares (`w14` on the root of a part whose markup uses it).
    /// A tracked formatting change's markup kept for the writer: every element must be of the
    /// main namespace (or the change is not kept, null), and attributes of any other
    /// namespace (a `w16du:dateUtc`) are left out, since the writer declares none of them.
    static String changeMarkup(String raw) {
        StringBuilder b = new StringBuilder(raw.length());
        int i = 0;
        int n = raw.length();
        while (i < n) {
            int lt = raw.indexOf('<', i);
            if (lt < 0) {
                b.append(raw, i, n);
                break;
            }
            b.append(raw, i, lt);
            int k = lt + 1;
            if (k < n && raw.charAt(k) == '/') {
                k++;
            }
            if (!raw.startsWith("w:", k)) {
                return null;
            }
            int nameEnd = k;
            while (nameEnd < n && " \t\r\n/>".indexOf(raw.charAt(nameEnd)) < 0) {
                nameEnd++;
            }
            b.append(raw, lt, nameEnd);
            int j = nameEnd;
            while (j < n) {
                char c = raw.charAt(j);
                if (c == '>' || c == '/') {
                    break;
                }
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    j++;
                    continue;
                }
                int eq = raw.indexOf('=', j);
                if (eq < 0 || eq + 1 >= n) {
                    return null;
                }
                char q = raw.charAt(eq + 1);
                int close = raw.indexOf(q, eq + 2);
                if ((q != '"' && q != '\'') || close < 0) {
                    return null;
                }
                String name = raw.substring(j, eq).trim();
                if (name.startsWith("w:")) {
                    b.append(' ').append(raw, j, close + 1);
                }
                j = close + 1;
            }
            int gt = raw.indexOf('>', j);
            if (gt < 0) {
                return null;
            }
            b.append(raw, j, gt + 1);
            i = gt + 1;
        }
        return b.toString();
    }

    private static boolean mainNamespaceOnly(String raw) {
        char quote = 0;
        for (int i = 0; i < raw.length(); i++) {
            char q = raw.charAt(i);
            if (quote != 0) {
                // inside an attribute value: a colon there (a w:date's time) is no prefix
                if (q == quote) {
                    quote = 0;
                }
                continue;
            }
            if (q == '"' || q == '\'') {
                quote = q;
                continue;
            }
            if (q != ':') {
                continue;
            }
            int at = i;
            if (at >= 3 && raw.charAt(at - 1) == '4' && raw.charAt(at - 2) == '1') {
                at -= 2;
            }
            if (at < 2 || raw.charAt(at - 1) != 'w') {
                return false;
            }
            char c = raw.charAt(at - 2);
            if (c != '<' && c != ' ' && c != '/') {
                return false;
            }
        }
        return true;
    }

    private static boolean in(String n, String[] names) {
        for (String k : names) {
            if (k.equals(n)) {
                return true;
            }
        }
        return false;
    }

    private void runProps(XmlScanner x, Props p) throws IOException {
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if (x.qname != null && x.qname.indexOf(':') >= 0 && !x.qname.startsWith("w:")) {
                // an extension element, such as a w14 text effect: not the w: property of
                // the same local name
                x.skipElement();
                continue;
            }
            if ("rFonts".equals(n)) {
                String f = x.attr("ascii") != null ? x.attr("ascii") : x.attr("hAnsi");
                String theme = x.attr("asciiTheme") != null ? x.attr("asciiTheme")
                        : x.attr("hAnsiTheme");
                if (f != null) {
                    p.font = f;
                    p.fontTheme = null;
                } else if (theme != null) {
                    p.font = null;
                    p.fontTheme = theme;
                }
            } else if ("b".equals(n)) {
                p.bold = Boolean.valueOf(onOff(x));
            } else if ("i".equals(n)) {
                p.italic = Boolean.valueOf(onOff(x));
            } else if ("u".equals(n)) {
                String v = x.attr("val");
                p.underline = Boolean.valueOf(v == null || !"none".equals(v));
                p.effect(TextStyle.DOUBLE_UNDERLINE, "double".equals(v));
            } else if ("strike".equals(n) || "dstrike".equals(n)) {
                p.strike = Boolean.valueOf(onOff(x));
                p.effect(TextStyle.DOUBLE_STRIKE, "dstrike".equals(n) && onOff(x));
            } else if ("vanish".equals(n)) {
                p.hidden = Boolean.valueOf(onOff(x));
            } else if (!effectProp(n, x, p) && "color".equals(n)) {
                String v = x.attr("val");
                p.color = v == null || "auto".equals(v) ? Integer.valueOf(TextStyle.DEFAULT.color)
                        : Integer.valueOf(hex(v, TextStyle.DEFAULT.color));
                runThemeColor(x, p);
            } else if ("sz".equals(n)) {
                int half = x.intAttr("val", 0);
                if (half > 0 && half <= 3276) {
                    p.size = Float.valueOf(half / 2f);
                }
            } else if ("highlight".equals(n)) {
                highlightProp(x.attr("val"), p);
            } else if ("shd".equals(n)) {
                String fill = x.attr("fill");
                if (fill != null && !"auto".equals(fill)) {
                    p.background = Integer.valueOf(hex(fill, TextStyle.NO_BACKGROUND));
                    p.highlight = null;
                }
                runThemeFill(x, p);
            } else if ("vertAlign".equals(n)) {
                String v = x.attr("val");
                p.script = "superscript".equals(v) ? TextStyle.SUPERSCRIPT : "subscript".equals(v)
                        ? TextStyle.SUBSCRIPT : TextStyle.BASELINE;
            }
            x.skipElement();
        }
    }

    private static final String[] EFFECT_NAMES = {"smallCaps", "caps", "outline", "shadow",
        "emboss", "imprint"};
    private static final int[] EFFECT_BITS = {TextStyle.SMALL_CAPS, TextStyle.ALL_CAPS,
        TextStyle.OUTLINE, TextStyle.SHADOW, TextStyle.EMBOSS, TextStyle.ENGRAVE};

    /// Reads the character effects, spacing, position and scale, true when `n` named one.
    private static boolean effectProp(String n, XmlScanner x, Props p) {
        for (int i = 0; i < EFFECT_NAMES.length; i++) {
            if (EFFECT_NAMES[i].equals(n)) {
                p.effect(EFFECT_BITS[i], onOff(x));
                return true;
            }
        }
        if ("spacing".equals(n)) {
            p.spacing = Float.valueOf(x.intAttr("val", 0) / 20f);
            return true;
        }
        if ("position".equals(n)) {
            p.position = Float.valueOf(x.intAttr("val", 0) / 2f);
            return true;
        }
        if ("w".equals(n)) {
            p.scale = Integer.valueOf(x.intAttr("val", 100));
            return true;
        }
        if ("eastAsianLayout".equals(n)) {
            String br = x.attr("combineBrackets");
            p.enclose = Integer.valueOf("round".equals(br) ? TextStyle.ENCLOSE_CIRCLE
                    : "square".equals(br) ? TextStyle.ENCLOSE_SQUARE : TextStyle.ENCLOSE_NONE);
            return true;
        }
        return false;
    }

    private static boolean onOff(XmlScanner x) {
        return onOffAttr(x.attr("val") == null ? "true" : x.attr("val"));
    }

    private static boolean onOffAttr(String v) {
        return v != null && !"0".equals(v) && !"false".equals(v) && !"off".equals(v);
    }

    static int numberFormat(String fmt) {
        if ("lowerRoman".equals(fmt)) {
            return PageSpec.NUMBER_LOWER_ROMAN;
        }
        if ("upperRoman".equals(fmt)) {
            return PageSpec.NUMBER_UPPER_ROMAN;
        }
        if ("lowerLetter".equals(fmt)) {
            return PageSpec.NUMBER_LOWER_LETTER;
        }
        if ("upperLetter".equals(fmt)) {
            return PageSpec.NUMBER_UPPER_LETTER;
        }
        return PageSpec.NUMBER_DECIMAL;
    }

    static int hex(String s, int fallback) {
        if (s == null || s.length() != 6) {
            return fallback;
        }
        int v = 0;
        for (int i = 0; i < 6; i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) {
                return fallback;
            }
            v = v * 16 + d;
        }
        return v;
    }

    private static final String[] HIGHLIGHTS = {"yellow", "ffff00", "green", "00ff00", "cyan",
        "00ffff", "magenta", "ff00ff", "blue", "0000ff", "red", "ff0000", "darkBlue", "000080",
        "darkCyan", "008080", "darkGreen", "008000", "darkMagenta", "800080", "darkRed",
        "800000", "darkYellow", "808000", "darkGray", "808080", "lightGray", "c0c0c0", "black",
        "000000", "white", "ffffff"};

    /// A `w:highlight`: the colour as the run's background, and the name as its highlight, so
    /// a save writes a highlight again rather than shading.
    private static void highlightProp(String name, Props p) {
        int rgb = highlight(name);
        p.background = Integer.valueOf(rgb);
        p.themeFill = null;
        p.highlight = rgb == TextStyle.NO_BACKGROUND ? null : name;
    }

    private static int highlight(String name) {
        for (int i = 0; i < HIGHLIGHTS.length; i += 2) {
            if (HIGHLIGHTS[i].equals(name)) {
                return hex(HIGHLIGHTS[i + 1], TextStyle.NO_BACKGROUND);
            }
        }
        return TextStyle.NO_BACKGROUND;
    }

    /// Resolves a run's `w:themeColor` (with `w:themeTint` and `w:themeShade`) against the
    /// document theme, keeping the reference so a save writes it back.
    private void runThemeColor(XmlScanner x, Props p) {
        String ref = DocTheme.themeRef(x.attr("themeColor"), x.attr("themeTint"), x.attr("themeShade"));
        int rgb = ref == null ? -1 : docTheme.resolve(ref);
        p.themeColor = rgb < 0 ? null : ref;
        if (rgb >= 0) {
            p.color = Integer.valueOf(rgb);
        }
    }

    /// The RGB a theme colour attribute family resolves to, or -1 when there is none.
    private int themeRgb(XmlScanner x, String scheme, String tint, String shade) {
        String ref = DocTheme.themeRef(x.attr(scheme), x.attr(tint), x.attr(shade));
        return ref == null ? -1 : docTheme.resolve(ref);
    }

    /// Resolves a `w:shd` `w:themeFill` (with `w:themeFillTint` and `w:themeFillShade`).
    private void runThemeFill(XmlScanner x, Props p) {
        String ref = DocTheme.themeRef(x.attr("themeFill"), x.attr("themeFillTint"),
                x.attr("themeFillShade"));
        int rgb = ref == null ? -1 : docTheme.resolve(ref);
        p.themeFill = rgb < 0 ? null : ref;
        if (rgb >= 0) {
            p.background = Integer.valueOf(rgb);
            p.highlight = null;
        }
    }

    private TextStyle style(Props p, String link, Revision revision) {
        String font = p.font;
        if (font == null) {
            font = p.fontTheme != null && p.fontTheme.startsWith("major") ? majorFont : minorFont;
        }
        if ("Times New Roman".equals(font)) {
            font = "Serif";
        } else if ("Arial".equals(font)) {
            font = "SansSerif";
        } else if ("Courier New".equals(font)) {
            font = "Monospace";
        }
        float size = p.size == null ? 11 : p.size.floatValue();
        TextStyle t = new TextStyle(font, size, p.color == null ? TextStyle.DEFAULT.color
                : p.color.intValue(), Boolean.TRUE.equals(p.bold), Boolean.TRUE.equals(p.italic),
                Boolean.TRUE.equals(p.underline), Boolean.TRUE.equals(p.strike),
                p.background == null ? TextStyle.NO_BACKGROUND : p.background.intValue(), link,
                p.script, revision)
                .withEffect(p.effectsOn | (Boolean.TRUE.equals(p.hidden) ? TextStyle.HIDDEN : 0), true)
                .withSpacing(p.spacing == null ? 0 : p.spacing.floatValue())
                .withPosition(p.position == null ? 0 : p.position.floatValue())
                .withScale(p.scale == null ? 100 : p.scale.intValue())
                .withRuby(p.ruby)
                .withEnclose(p.enclose == null ? TextStyle.ENCLOSE_NONE : p.enclose.intValue());
        if (p.themeColor != null && p.color != null) {
            t = t.withThemeColor(p.themeColor, p.color.intValue());
        }
        if (p.highlight != null && p.background != null) {
            t = t.withHighlight(p.highlight, p.background.intValue());
        } else if (p.themeFill != null && p.background != null) {
            t = t.withThemeFill(p.themeFill, p.background.intValue());
        }
        return t;
    }

    /// The run properties inside a docDefaults element, or null.
    private static String rPrOf(String raw) {
        int at = raw == null ? -1 : raw.indexOf("<w:rPr");
        if (at < 0) {
            return null;
        }
        int end = raw.indexOf("</w:rPr>", at);
        return end < 0 ? raw.substring(at) : raw.substring(at, end);
    }

    /// The language a style's run properties state, or its nearest basedOn ancestor's; null
    /// when none does.
    private String styleLanguage(Style st) {
        for (int guard = 0; st != null && guard < 64; guard++) {
            String l = wordLanguage(rPrOf(st.raw));
            if (l != null) {
                return l;
            }
            st = st.basedOn == null ? null : styles.get(st.basedOn);
        }
        return null;
    }

    /// The `w:val` of a `w:lang` in carried run markup, the run's language, or null.
    static String wordLanguage(String markup) {
        int at = markup == null ? -1 : markup.indexOf("<w:lang ");
        if (at < 0) {
            return null;
        }
        int end = markup.indexOf('>', at);
        int v = markup.indexOf("w:val=\"", at);
        if (v < 0 || end < 0 || v > end) {
            return null;
        }
        int q = markup.indexOf('"', v + 7);
        return q < 0 ? null : markup.substring(v + 7, q);
    }

    /// A `w:ruby`: the base text with its phonetic guide.
    private void ruby(XmlScanner x, ParaState st, Props p) throws IOException {
        String guide = "";
        String base = "";
        String rubyPr = "";
        String guidePr = "";
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("rubyPr".equals(x.name)) {
                String raw = x.rawElement();
                rubyPr = wordOnly(raw) ? raw : "";
            } else if ("rt".equals(x.name)) {
                String raw = x.rawElement();
                guide = texts(reread(raw));
                int a = raw.indexOf("<w:rPr>");
                int z = raw.indexOf("</w:rPr>");
                guidePr = a > 0 && z > a && raw.indexOf("<w:rPr>", a + 1) < 0 ? raw.substring(a, z + 8) : "";
                if (!wordOnly(guidePr)) {
                    guidePr = "";
                }
            } else if ("rubyBase".equals(x.name)) {
                base = texts(x);
            } else {
                x.skipElement();
            }
        }
        if (base.length() > 0) {
            Props q = p.copy();
            q.ruby = guide;
            TextStyle s = style(q, st.link, st.revision);
            st.append(base, rubyPr.length() > 0 ? s.withRubyMarkup(rubyPr, guidePr) : s);
        }
    }

    /// The text of every `w:t` under the current element, read to its end.
    private static String texts(XmlScanner x) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("t".equals(x.name)) {
                b.append(x.elementText());
            } else if ("rPr".equals(x.name)) {
                x.skipElement();
            } else {
                b.append(texts(x));
            }
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ inline content

    private void inline(XmlScanner x, ParaState st) throws IOException {
        String n = x.name;
        if ("oMath".equals(n) || "oMathPara".equals(n)) {
            // m:r and m:t share local names with w:r and w:t, so the whole subtree is read here
            String raw = inMainBody || keptPart != null ? x.rawElement() : null;
            Equation eq = new Equation(MathXml.readOmml(raw == null ? x : reread(raw)),
                    "oMathPara".equals(n), true);
            eq.ommlXml = raw == null ? null : keptRun(raw);
            st.append(eq, style(st.base, st.link, st.revision));
        } else if ("permStart".equals(n) || "permEnd".equals(n) || isRangeMark(n)) {
            String tag = isRangeMark(n) ? rangeTag(x) : permissionTag(x);
            if (tag != null) {
                (st.text.length() == 0 ? st.permBefore : st.permAfter).add(tag);
            }
        } else if ("bookmarkStart".equals(n)) {
            String name = x.attr("name");
            if (name != null) {
                bookmarkId(name, x.attr("id"));
                st.bookmarks.add(name);
            }
            x.skipElement();
        } else if ("subDoc".equals(n)) {
            // a master document's link to a sub-document: Word keeps no copy of its content,
            // so the paragraph shows the file's name until the link is updated
            String[] rel = rels.get(x.attr("id"));
            if (rel != null && rel[1] != null && rel[1].length() > 0 && !subDocs.containsKey(st.id)) {
                subDocs.put(st.id, rel[1]);
                int slash = rel[1].lastIndexOf('/');
                st.text.append("[Sub-document: " + rel[1].substring(slash + 1) + "]", TextStyle.DEFAULT);
            }
            x.skipElement();
        } else if ("r".equals(n)) {
            if (codeCarry != null && carryOwner != st) { //NOPMD CompareObjectsWithEquals - the same paragraph
                carryRun(x.rawElement(), st);
            } else if (st.trackedCode != null && st.fieldDepth == 1 && !st.fieldResult
                    && st.codeXml == null) {
                String raw = x.rawElement();
                trackCodeRun(st, raw);
                run(reread(raw), st);
            } else if (st.codeXml != null && st.fieldDepth > 0 && !st.fieldResult) {
                String raw = x.rawElement();
                if (st.fieldDepth == 1) {
                    trackCodeRun(st, raw);
                }
                String kept = keptRun(raw);
                if (kept == null) {
                    st.codeXml = null;
                } else {
                    st.codeXml.append(kept);
                }
                run(reread(raw), st);
            } else {
                run(x, st);
            }
        } else if ("hyperlink".equals(n) && x.isEmptyElement()) {
            // an empty link covers nothing: a zero-width mark kept where it stood, without the
            // relationship, which names a target only the source package holds
            StringBuilder b = new StringBuilder("<w:hyperlink");
            String[] attrs = {"tgtFrame", "tooltip", "docLocation", "history", "anchor"};
            for (String a : attrs) {
                String v = x.attr(a);
                if (v != null) {
                    b.append(" w:").append(a).append("=\"").append(escapeAttr(v)).append('"');
                }
            }
            x.skipElement();
            (st.text.length() == 0 ? st.permBefore : st.permAfter).add(b.append("/>").toString());
        } else if ("hyperlink".equals(n)) {
            String saved = st.link;
            String rid = x.attr("id");
            String anchor = x.attr("anchor");
            String[] rel = rid == null ? null : rels.get(rid);
            st.link = rel != null ? rel[1] : anchor != null ? "#" + anchor : "";
            children(x, st);
            st.link = saved;
        } else if ("ins".equals(n) || "moveTo".equals(n) || "del".equals(n)
                || "moveFrom".equals(n)) {
            Revision saved = st.revision;
            String kind = "del".equals(n) ? Revision.DELETE : "moveFrom".equals(n) ? Revision.MOVE_FROM
                    : "moveTo".equals(n) ? Revision.MOVE_TO : Revision.INSERT;
            // an insertion or deletion inside moved text keeps the move around it
            st.revision = new Revision(x.attr("id"), kind, x.attr("author"), x.attr("date"),
                    st.moveName, saved);
            if (st.fieldDepth == 1 && !st.fieldResult && st.trackedCode != null) {
                // a tracked change inside a field's code (the old target of an edited
                // HYPERLINK): kept as read, so the code's history survives while unedited
                String raw = x.rawElement();
                if (raw.indexOf("fldChar") >= 0 || !wordOnly(raw)) {
                    st.trackedCode = null;
                } else {
                    st.trackedCode.append(raw);
                    st.codeTracked = true;
                }
                // its runs are in the tracked code already, with the change around them
                StringBuilder kept = st.trackedCode;
                st.trackedCode = null;
                children(reread(raw), st);
                if (st.trackedCode == null && st.fieldDepth == 1 && !st.fieldResult) {
                    st.trackedCode = kept;
                }
            } else {
                children(x, st);
            }
            st.revision = saved;
        } else if ("fldSimple".equals(n)) {
            String instr = x.attr("instr");
            RichText.Builder saved = st.result;
            int depth = st.fieldDepth;
            boolean wasResult = st.fieldResult;
            st.fieldDepth = depth + 1;
            st.fieldResult = true;
            st.result = new RichText.Builder();
            st.fieldStyle = null;
            children(x, st);
            RichText result = st.result.build();
            st.result = saved;
            st.fieldDepth = depth;
            st.fieldResult = wasResult;
            st.fieldSimple = true;
            emitField(st, instr, result);
            st.fieldSimple = false;
        } else if ("sdt".equals(n)) {
            inlineSdt(x, st);
        } else if ("smartTag".equals(n)) {
            smartTag(x, st, "smartTag");
        } else if ("customXml".equals(n) && x.attr("element") != null) {
            // custom XML markup around runs: carried the way a smart tag is
            smartTag(x, st, "customXml");
        } else if (("dir".equals(n) || "bdo".equals(n)) && x.attr("val") != null) {
            // a bidirectional embedding or override: its runs carry the start tag in
            // TextStyle.wrap, so the range splits and merges with them and is written back
            StringBuilder open = new StringBuilder("<w:").append(n).append(" w:val=\"");
            DocxWriter.esc(open, x.attr("val"));
            open.append("\">");
            String saved = st.wrap;
            st.wrap = saved + open;
            children(x, st);
            st.wrap = saved;
        } else if ("customXml".equals(n)
                || "sdtContent".equals(n) || "dir".equals(n) || "bdo".equals(n)) {
            children(x, st);
        } else if ("commentRangeStart".equals(n)) {
            String id = x.attr("id");
            if (id != null && !commentStarts.containsKey(id)) {
                commentStarts.put(id, new String[] {st.id, String.valueOf(st.text.length())});
                commentOrder.add(id);
            }
            x.skipElement();
        } else if ("commentRangeEnd".equals(n)) {
            String id = x.attr("id");
            if (id != null) {
                commentEnds.put(id, new String[] {st.id, String.valueOf(st.text.length())});
            }
            x.skipElement();
        } else if ("moveFromRangeStart".equals(n) || "moveToRangeStart".equals(n)) {
            st.moveName = x.attr("name");
            x.skipElement();
        } else {
            x.skipElement();
        }
    }

    /// What a w:sdtPr says: a control with no value yet and whether its placeholder shows.
    /// `control` stays null for a structured document tag this reader keeps only as its content
    /// (a citation, a bibliography, a repeating section's item, an untyped and unnamed one).
    private static final class SdtSpec {
        ContentControl control;
        boolean placeholder;
    }

    private static SdtSpec sdtPr(XmlScanner x) throws IOException {
        SdtSpec spec = new SdtSpec();
        int type = -1;
        boolean other = false;
        boolean named = false;
        String tag = null;
        String title = null;
        String gallery = null;
        String format = null;
        String lock = null;
        boolean checked = false;
        List<String> items = new ArrayList<String>();
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if ("alias".equals(n)) {
                title = x.attr("val");
                named = true;
            } else if ("tag".equals(n)) {
                tag = x.attr("val");
                named = true;
            } else if ("lock".equals(n)) {
                lock = x.attr("val");
            } else if ("showingPlcHdr".equals(n)) {
                spec.placeholder = !"0".equals(x.attr("val")) && !"false".equals(x.attr("val"));
            } else if ("citation".equals(n) || "bibliography".equals(n) || "equation".equals(n)
                    || "group".equals(n) || "docPartList".equals(n) || "repeatingSectionItem".equals(n)) {
                other = true;
            } else if (ContentControl.typeOf(n) >= 0) {
                type = ContentControl.typeOf(n);
                // the children of the type element carry its settings
                for (int c = x.next(); c != XmlScanner.END; c = x.next()) {
                    if (c == XmlScanner.EOF) {
                        throw new IOException("The Word document is truncated");
                    }
                    if (c != XmlScanner.START) {
                        continue;
                    }
                    String k = x.name;
                    if ("listItem".equals(k)) {
                        String d = x.attr("displayText");
                        String v = x.attr("value");
                        items.add(d != null ? d : v == null ? "" : v);
                    } else if ("checked".equals(k)) {
                        String v = x.attr("val");
                        checked = "1".equals(v) || "true".equals(v);
                    } else if ("dateFormat".equals(k)) {
                        format = x.attr("val");
                    } else if ("docPartGallery".equals(k)) {
                        gallery = x.attr("val");
                    }
                    x.skipElement();
                }
                continue;
            }
            x.skipElement();
        }
        if (other || type < 0 && !named) {
            return spec;
        }
        boolean lockContent = "contentLocked".equals(lock) || "sdtContentLocked".equals(lock);
        boolean lockControl = "sdtLocked".equals(lock) || "sdtContentLocked".equals(lock);
        spec.control = new ContentControl(type < 0 ? ContentControl.RICH_TEXT : type, tag, title, null,
                null, items.toArray(new String[items.size()]), format, gallery, checked,
                lockContent, lockControl, false);
        return spec;
    }

    /// Reads the current element's content, or the element itself, as plain text, the way a
    /// field's result is read.
    private String capture(XmlScanner x, ParaState st, boolean whole) throws IOException {
        RichText.Builder saved = st.result;
        int depth = st.fieldDepth;
        boolean wasResult = st.fieldResult;
        TextStyle savedStyle = st.fieldStyle;
        st.fieldDepth = depth + 1;
        st.fieldResult = true;
        st.result = new RichText.Builder();
        if (whole) {
            inline(x, st);
        } else {
            children(x, st);
        }
        String t = st.result.build().displayText();
        st.result = saved;
        st.fieldDepth = depth;
        st.fieldResult = wasResult;
        st.fieldStyle = savedStyle;
        return t;
    }

    private void inlineSdt(XmlScanner x, ParaState st) throws IOException {
        StringBuilder rawProps = new StringBuilder();
        SdtSpec spec = null;
        boolean keep = inMainBody || keptPart != null;
        String props = null;
        String endProps = null;
        String content = null;
        String value = "";
        List<String> items = new ArrayList<String>();
        TextStyle style = style(st.base, st.link, st.revision);
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("sdtPr".equals(x.name)) {
                if (keep) {
                    String raw = x.rawElement();
                    rawProps.setLength(0);
                    rawProps.append(raw);
                    props = keptRun(raw);
                    spec = sdtPr(reread(raw));
                } else {
                    spec = sdtPr(x);
                }
            } else if ("sdtEndPr".equals(x.name) && keep) {
                String raw = x.rawElement();
                rawProps.append(raw);
                endProps = keptRun(raw);
            } else if ("sdtContent".equals(x.name)) {
                if (spec == null || spec.control == null) {
                    // a control the model has no type for (a citation, a document part, a
                    // grab bag) wraps its runs as read, the way a smart tag does
                    String open = props == null ? null
                            : keptRun("<w:sdt>" + rawProps + "<w:sdtContent>");
                    String saved = st.wrap;
                    if (open != null) {
                        st.wrap = saved + open;
                    }
                    children(x, st);
                    st.wrap = saved;
                } else if (spec.control.type == ContentControl.REPEATING_SECTION) {
                    for (int c = x.next(); c != XmlScanner.END; c = x.next()) {
                        if (c == XmlScanner.EOF) {
                            throw new IOException("The Word document is truncated");
                        }
                        if (c == XmlScanner.START) {
                            items.add(capture(x, st, true));
                        }
                    }
                } else if (keep) {
                    String raw = x.rawElement();
                    // a reference to a note or a comment is renumbered on save, so content
                    // naming one is never repeated as it was
                    if (raw.indexOf("Reference ") < 0 && raw.indexOf("commentRange") < 0) {
                        content = keptRun(raw);
                    }
                    value = capture(reread(raw), st, false);
                } else {
                    value = capture(x, st, false);
                }
            } else {
                x.skipElement();
            }
        }
        if (spec == null || spec.control == null) {
            return;
        }
        ContentControl c = spec.control;
        if (c.type == ContentControl.REPEATING_SECTION) {
            c = c.withItems(items.toArray(new String[items.size()]));
        } else if (spec.placeholder) {
            c = c.withProperties(c.tag, c.title, value);
        } else if (c.type != ContentControl.CHECK_BOX) {
            c = c.withText(value);
        }
        if (props != null) {
            c = c.withSourceProps(props, endProps);
            if (content != null) {
                c = c.withSourceContent(content);
            }
        }
        st.append(c, style);
    }

    /// A w:bookmarkStart in a row or a cell, outside any paragraph: it goes on the last
    /// paragraph of `before` when given, otherwise on the paragraph that follows.
    private void rowBookmark(XmlScanner x, List<Block> before) throws IOException {
        String name = x.attr("name");
        if (name != null && blockBookmarks.size() < MAX_BLOCK_BOOKMARKS) {
            bookmarkId(name, x.attr("id"));
            blockBookmarks.add(name);
            if (before != null) {
                attachBlockBookmarks(before);
            }
        }
        x.skipElement();
    }

    /// Puts the pending block bookmarks on the last paragraph of `blocks`, if it has one.
    private void attachBlockBookmarks(List<Block> blocks) {
        if (blockBookmarks.isEmpty()) {
            return;
        }
        for (int i = blocks.size() - 1; i >= 0; i--) {
            if (blocks.get(i) instanceof Paragraph) {
                Paragraph last = (Paragraph) blocks.get(i);
                List<String> names = new ArrayList<String>(last.bookmarks);
                names.addAll(blockBookmarks);
                blockBookmarks.clear();
                blocks.set(i, last.withBookmarks(names));
                return;
            }
        }
    }

    /// A body-level w:sdt. A repeating section becomes a paragraph holding the control, one item
    /// per nested w15:repeatingSectionItem; any other keeps only its content, as before.
    ///
    /// With `keep`, the properties are kept as read and put back around the blocks of the content
    /// on save (see Document#sourceSdt). Only the properties are copied, never the content, so a
    /// deep nesting costs no more than reading it.
    private void blockSdt(XmlScanner x, List<Block> out, boolean body, boolean keep)
            throws IOException {
        SdtSpec spec = null;
        List<String> items = null;
        StringBuilder props = keep ? new StringBuilder() : null;
        int before = out.size();
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("sdtPr".equals(x.name)) {
                if (props == null) {
                    spec = sdtPr(x);
                } else {
                    String raw = x.rawElement();
                    props.append(raw);
                    spec = sdtPr(reread(raw));
                }
            } else if ("sdtEndPr".equals(x.name) && props != null) {
                props.append(x.rawElement());
            } else if ("sdtContent".equals(x.name) && spec != null && spec.control != null
                    && spec.control.type == ContentControl.REPEATING_SECTION && props == null) {
                // kept properties (props) read a repeating section's items as the blocks they
                // are, each inside its own kept w15:repeatingSectionItem, rather than flattened
                items = new ArrayList<String>();
                for (int c = x.next(); c != XmlScanner.END; c = x.next()) {
                    if (c == XmlScanner.EOF) {
                        throw new IOException("The Word document is truncated");
                    }
                    if (c != XmlScanner.START) {
                        continue;
                    }
                    List<Block> tmp = new ArrayList<Block>();
                    content(x, tmp, body);
                    StringBuilder t = new StringBuilder();
                    for (Block blk : tmp) {
                        if (blk instanceof Paragraph) {
                            if (t.length() > 0) {
                                t.append(' ');
                            }
                            t.append(((Paragraph) blk).text.plainText());
                        }
                    }
                    items.add(t.toString());
                }
            } else if ("sdtContent".equals(x.name)) {
                content(x, out, body);
            } else {
                x.skipElement();
            }
        }
        if (items != null && spec != null) {
            ContentControl c = spec.control.withItems(items.toArray(new String[items.size()]));
            RichText.Builder t = new RichText.Builder();
            t.append(c, TextStyle.DEFAULT);
            out.add(new Paragraph(ids.next('p'), t.build()));
        } else if (props != null && out.size() > before) {
            keepSdt(props.toString(), out.get(before).id(), out.get(out.size() - 1).id());
        } else if (props != null && items == null) {
            // a control with no content at all (Word leaves one behind when its placeholder
            // part is gone): kept whole, ahead of the block that follows it
            String whole = keptRun("<w:sdt>" + props + "</w:sdt>");
            if (whole != null) {
                emptySdts.add(new Object[] {out, Integer.valueOf(before), whole});
            }
        }
    }

    // content controls with no content: the block list, the index of the block after it and
    // the markup, resolved to a block id once the list is complete
    private final List<Object[]> emptySdts = new ArrayList<Object[]>();

    /// Turns each empty content control into a wrapper of the block that follows it (opening
    /// with the whole control and closing with nothing) or, at the end of its list, of the block
    /// before it (closing with it).
    private void resolveEmptySdts() {
        for (Object[] o : emptySdts) {
            List<?> out = (List<?>) o[0];
            int at = ((Integer) o[1]).intValue();
            String whole = (String) o[2];
            if (at < out.size() && out.get(at) instanceof Block) {
                String id = ((Block) out.get(at)).id();
                sdtWraps.add(new String[] {id, id, whole, ""});
            } else if (at > 0 && at <= out.size() && out.get(at - 1) instanceof Block) {
                String id = ((Block) out.get(at - 1)).id();
                sdtWraps.add(new String[] {id, id, "", whole});
            }
        }
        emptySdts.clear();
    }

    // the paragraphs holding a w:subDoc, by id, each with the sub-document's link target
    private final Map<String, String> subDocs = new HashMap<String, String>();

    // the placeholders of the main body's w:altChunk elements, see Document#sourceAltChunks
    private final Map<String, String> altChunks = new HashMap<String, String>();

    /// A w:altChunk: content imported from another file (HTML, RTF, a whole document) that
    /// Word merges in when it opens the file. The model cannot show it, so a placeholder
    /// paragraph names it, and the element is kept whole as an empty wrapper of that
    /// placeholder: written back, with the part its relationship names, in the placeholder's
    /// place, and gone with it when the placeholder is deleted.
    private void altChunk(XmlScanner x, List<Block> out) throws IOException {
        String[] rel = rels.get(x.attr("id"));
        String whole = keptRun(x.rawElement());
        if (whole == null) {
            return;
        }
        String name = rel == null ? "" : rel[1];
        int slash = name.lastIndexOf('/');
        String text = "[Imported content: " + (slash < 0 ? name : name.substring(slash + 1)) + "]";
        RichText.Builder t = new RichText.Builder();
        t.append(text, TextStyle.DEFAULT);
        Paragraph p = new Paragraph(ids.next('p'), t.build());
        out.add(p);
        sdtWraps.add(new String[] {p.id(), p.id(), whole, ""});
        altChunks.put(p.id(), text);
    }

    // the block-level content controls kept as read, see Document#sourceSdt
    private final List<String[]> sdtWraps = new ArrayList<String[]>();

    /// Records the wrapper of a block-level w:sdt, whose w:sdtPr and w:sdtEndPr were `props`
    /// as the file had them, around the blocks `first` to `last`.
    private void keepSdt(String props, String first, String last) {
        String open = keptRun("<w:sdt>" + props + "<w:sdtContent>");
        if (open != null) {
            sdtWraps.add(new String[] {first, last, open, "</w:sdtContent></w:sdt>"});
        }
    }

    /// A w:smartTag (or w:customXml, named by `tagName`): its runs are read as any others, each carrying the tag's start tag and
    /// properties in TextStyle.wrap so the writer puts the tag back around them.
    private void smartTag(XmlScanner x, ParaState st, String tagName) throws IOException {
        StringBuilder open = new StringBuilder("<w:").append(tagName);
        for (int i = 0; i < x.attrCount(); i++) {
            String a = x.attrName(i);
            String local = a.indexOf(':') < 0 ? a : a.substring(a.indexOf(':') + 1);
            if ("uri".equals(local) || "element".equals(local)) {
                open.append(" w:").append(local).append("=\"");
                DocxWriter.esc(open, x.attrValue(i));
                open.append('"');
            }
        }
        open.append('>');
        String saved = st.wrap;
        st.wrap = saved + open;
        String props = "";
        boolean content = false;
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ((tagName + "Pr").equals(x.name)) {
                String raw = x.rawElement();
                if (mainNamespaceOnly(raw)) {
                    props = raw;
                    st.wrap = saved + open + raw;
                }
            } else {
                content = true;
                inline(x, st);
            }
        }
        st.wrap = saved;
        if (!content) {
            // a tag around nothing (Word keeps one holding only its properties, a document
            // classification): no run carries it, so it is an empty mark of the paragraph,
            // written where permission marks are
            String tag = open + props + "</w:" + tagName + ">";
            (st.text.length() == 0 ? st.permBefore : st.permAfter).add(tag);
        }
    }

    private void children(XmlScanner x, ParaState st) throws IOException {
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e == XmlScanner.START) {
                inline(x, st);
            }
        }
    }

    private void emitField(ParaState st, String instr, RichText result) {
        String trimmed = instr == null ? "" : instr.trim();
        if (Ids.asciiLower(trimmed).startsWith("hyperlink")) {
            String target = hyperlinkTarget(trimmed);
            for (int i = 0; i < result.runCount(); i++) {
                Inline o = result.runObject(i);
                TextStyle s = result.runStyle(i).withLink(target).withLinkField(trimmed);
                if (st.codeTracked && st.trackedCode != null && s.revision == null) {
                    s = s.withLinkCode(st.trackedCode.toString());
                }
                if (o != null) {
                    st.append(o, s);
                } else {
                    st.append(result.runText(i), s);
                }
            }
            return;
        }
        TextStyle s = st.fieldStyle != null ? st.fieldStyle : style(st.base, st.link, st.revision);
        if (hasPicture(result)) {
            // a result holding a picture (an INCLUDEPICTURE's embedded copy of its linked
            // image): a Field keeps its result as text and would drop it, so the field is
            // held as its marks around the result runs, as a result over several paragraphs
            // is, and the picture stays a picture of the paragraph
            TextStyle ms = st.fieldCodeStyle != null ? st.fieldCodeStyle : s;
            st.text.append(new FieldMark(trimmed, st.fieldLocked, st.formData), ms);
            st.text.append(result);
            st.text.append(new FieldMark(null, false, null), st.fieldMarkStyle != null
                    ? st.fieldMarkStyle : ms);
            st.fieldCodeStyle = null;
            st.formData = null;
            st.fieldLocked = false;
            return;
        }
        Field f = new Field(trimmed, result.displayText(), st.fieldLocked);
        if (st.fieldSimple && st.formData == null) {
            f = f.withDocxSimple(true);
        }
        if (result.runCount() > 1) {
            // a result in several formats keeps each run's; the writer uses them while the
            // result text is unchanged
            f = f.withResultRuns(result);
        }
        if (!st.fieldSimple && st.fieldCodeStyle != null && !st.fieldCodeStyle.equals(s)) {
            f = f.withDocxCodeStyle(st.fieldCodeStyle);
        }
        st.fieldCodeStyle = null;
        st.append(st.formData == null ? f : f.withDocxFormData(st.formData), s);
        st.formData = null;
        st.fieldLocked = false;
    }

    /// Whether any run of `r` is a picture.
    private static boolean hasPicture(RichText r) {
        for (int i = 0; i < r.runCount(); i++) {
            if (r.runObject(i) instanceof Picture) {
                return true;
            }
        }
        return false;
    }

    static String hyperlinkTarget(String instr) {
        int q = instr.indexOf('"');
        if (q >= 0) {
            int end = instr.indexOf('"', q + 1);
            String url = end > q ? instr.substring(q + 1, end) : instr.substring(q + 1);
            if (instr.indexOf("\\l") >= 0 && instr.indexOf("\\l") < q) {
                return "#" + url;
            }
            return url;
        }
        return lastWord(instr);
    }

    /// The last space-separated word of a field instruction, or "" when it has only one.
    /// Not `String.split`: the device's class library has no regular expressions there.
    static String lastWord(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == ' ') {
            end--;
        }
        int i = s.lastIndexOf(' ', end - 1);
        return i < 0 ? "" : s.substring(i + 1, end);
    }

    private void run(XmlScanner x, ParaState st) throws IOException {
        Props p = st.base == null ? defaults.copy() : st.base.copy();
        Props direct = null;
        String markup = null;
        String change = null;
        TextStyle before = null;
        String charStyle = null;
        Note pendingNote = null;
        TextStyle pendingStyle = null;
        boolean afterBegin = false;
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if (afterBegin) {
                st.beginRunClean = false;
            }
            if ("rPr".equals(n)) {
                direct = new Props();
                charStyle = runPropsWithStyle(x, direct);
                markup = direct.markup;
                change = direct.change;
                before = change == null ? null : runBefore(st, change);
                if (charStyle != null && customCharStyle(charStyle) == null) {
                    // a built-in character style (Hyperlink, a note reference) the model folds
                    // into the run's formatting: its reference was in the file, so a save keeps it
                    String ref = DocxWriter.RSTYLE_OPEN + attrEsc(charStyle) + "\"/>";
                    markup = markup == null ? ref : markup + ref;
                }
                if (charStyle != null) {
                    p.overlay(styleRun(charStyle));
                }
                p.overlay(direct);
                continue;
            }
            TextStyle style = style(p, st.link, st.revision);
            if (markup != null) {
                style = style.withMarkup(markup).withLanguage(wordLanguage(markup));
            }
            String charName = customCharStyle(charStyle);
            if (charName != null) {
                style = style.withCharStyle(charName);
            }
            if (change != null) {
                style = style.withFormatChange(change, before);
            }
            if (("t".equals(n) || "delText".equals(n)) && pendingNote != null) {
                String mark = x.elementText();
                st.append(new Note(pendingNote.id, pendingNote.kind, mark.length() == 0 ? null
                        : mark, pendingNote.blocks), pendingStyle);
                pendingNote = null;
                continue;
            }
            if ("t".equals(n) || "delText".equals(n)) {
                st.append(x.elementText(), style);
                continue;
            }
            if ("instrText".equals(n) || "delInstrText".equals(n)) {
                String t = x.elementText();
                // deleted code inside a field that itself stays is the instruction's old
                // text: joining it to the live code would make one instruction of two
                // (HYPERLINK "a"HYPERLINK "b"). Only a field deleted whole reads its code
                // from deleted text
                boolean stale = "delInstrText".equals(n) && !st.fieldBeginDeleted;
                if (st.fieldDepth == 1 && !st.fieldResult && !stale) {
                    st.instr.append(t);
                }
                continue;
            }
            if ("tab".equals(n) && st.fieldDepth == 1 && !st.fieldResult) {
                // a tab among a field's code runs is part of the instruction (an INDEX's
                // \e separator); the writer gives it back as a w:tab in the code run
                st.instr.append('\t');
            } else if ("ptab".equals(n)) {
                st.append(new PositionalTab(x.attr("alignment"), x.attr("relativeTo"),
                        x.attr("leader")), style);
            } else if ("tab".equals(n)) {
                st.append("\t", style);
            } else if ("br".equals(n)) {
                String type = x.attr("type");
                if ("column".equals(type) && st.text.length() == 0) {
                    st.columnBreak = true;
                } else if ("page".equals(type) || "column".equals(type)) {
                    // a break, never a line break; one at the paragraph's start stays a w:br
                    // too, so the file keeps its own spelling rather than gaining a
                    // pageBreakBefore on what may be an otherwise empty paragraph
                    st.append(TextBreak.of(type), style);
                } else {
                    st.append("\n", style);
                }
            } else if ("cr".equals(n)) {
                st.append("\n", style);
            } else if ("noBreakHyphen".equals(n)) {
                // a non-breaking hyphen is its own character (U+2011), so the writer can give
                // it back as a w:noBreakHyphen rather than a plain hyphen that may break
                st.append(String.valueOf((char) 0x2011), style);
            } else if ("softHyphen".equals(n)) {
                st.append(String.valueOf((char) 0xad), style);
            } else if ("ruby".equals(n)) {
                ruby(x, st, p);
                continue;
            } else if ("sym".equals(n)) {
                // a symbol glyph: the code in its symbol font, kept in the private use range
                // (F000-F0FF) a symbol font maps its glyphs to, and drawn in that font. The
                // writer gives such a character back as a w:sym of the run's font
                int code = hex4(x.attr("char"));
                String symFont = x.attr("font");
                if (code > 0 && code < 0x100 && symFont != null && symFont.length() > 0) {
                    code += 0xf000;
                }
                if (code > 0) {
                    TextStyle symStyle = symFont != null && symFont.length() > 0
                            ? style.withFont(symFont) : style;
                    if (code >= 0xf000 && code <= 0xf0ff) {
                        symStyle = symStyle.withEffect(TextStyle.SYMBOL, true);
                    }
                    st.append(String.valueOf((char) code), symStyle);
                }
            } else if ("fldChar".equals(n)) {
                if ("begin".equals(x.attr("fldCharType")) && st.fieldDepth == 0) {
                    st.fieldLocked = onOffAttr(x.attr("fldLock"));
                }
                boolean begin = "begin".equals(x.attr("fldCharType"));
                fieldChar(x.attr("fldCharType"), st, style);
                if (st.fieldDepth == 1) {
                    // the field's own runs: a field left open with no result text keeps their
                    // revision and format change through this style, not the paragraph's
                    st.fieldMarkStyle = style;
                }
                if (begin && st.fieldDepth == 1) {
                    st.fieldCodeStyle = style;
                    // a form field's data (its name, entries, defaults), kept as written
                    st.formData = fieldFormData(x);
                    afterBegin = true;
                    continue;
                }
            } else if ("commentReference".equals(n)) {
                // a comment anchored by its reference alone, with no range around any text:
                // it marks the point where the reference sits
                String id = x.attr("id");
                if (id != null && st.revision != null && Revision.INSERT.equals(st.revision.kind)) {
                    // the reference run sits in a w:ins: the comment is itself a tracked insertion
                    commentRevisions.put(id, st.revision);
                }
                if (id != null && !commentStarts.containsKey(id)) {
                    String[] at = new String[] {st.id, String.valueOf(st.text.length())};
                    commentStarts.put(id, at);
                    commentOrder.add(id);
                    if (!commentEnds.containsKey(id)) {
                        commentEnds.put(id, at);
                    }
                }
            } else if ("footnoteReference".equals(n) || "endnoteReference".equals(n)) {
                boolean foot = "footnoteReference".equals(n);
                String id = x.attr("id");
                List<Block> body = id == null ? null : (foot ? footnotes : endnotes).get(id);
                if (body != null) {
                    Note note = new Note("n" + ++noteCounter, foot ? Note.FOOTNOTE
                            : Note.ENDNOTE, null, body);
                    if (onOffAttr(x.attr("customMarkFollows"))) {
                        pendingNote = note;
                        pendingStyle = style;
                    } else {
                        st.append(note, style);
                    }
                }
            } else if ("drawing".equals(n)) {
                drawingLink = null;
                String raw = inMainBody || keptPart != null ? x.rawElement() : null;
                Picture pic;
                if (raw == null) {
                    pic = drawing(x);
                } else if (raw.indexOf("drawingml/2006/chart\"") >= 0
                        || raw.indexOf("drawingml/2006/diagram\"") >= 0) {
                    // a chart or SmartArt is written from its own parts by the model
                    pic = drawing(reread(raw));
                    if (pic == null) {
                        // the model cannot draw it (a chart, or SmartArt missing a part): it
                        // still carries the source markup, never vanishes from the save
                        pic = kept(null, raw);
                    }
                } else {
                    // kept as read (relative sizes, effects, locks) while it stays unedited
                    pic = kept(drawing(reread(raw)), raw);
                }
                if (pic != null) {
                    st.append(pic, drawingLink == null ? style : style.withLink(drawingLink));
                }
                continue;
            } else if ("AlternateContent".equals(n)) {
                // Word wraps a shape in a choice of a drawing and a VML fallback: read the
                // drawing, never both
                drawingLink = null;
                String raw = inMainBody || keptPart != null ? x.rawElement() : null;
                XmlScanner sub = raw == null ? x : reread(raw);
                Picture pic = kept(alternate(sub), raw);
                if (pic != null) {
                    st.append(pic, drawingLink == null ? style : style.withLink(drawingLink));
                }
                continue;
            } else if ("pict".equals(n) && skipPict) {
                x.skipElement();
                continue;
            } else if ("pict".equals(n) || "object".equals(n)) {
                String raw = inMainBody || keptPart != null ? x.rawElement() : null;
                Picture pic = kept(vml(raw == null ? x : reread(raw)), raw);
                if (pic != null) {
                    st.append(pic, style);
                }
                continue;
            }
            x.skipElement();
        }
        if (pendingNote != null) {
            st.append(pendingNote, pendingStyle);
        }
    }

    /// The style a run had before its tracked formatting change `change`, resolved from the
    /// paragraph's base as the run's own is; null when the record states no properties.
    private TextStyle runBefore(ParaState st, String change) {
        Props old = new Props();
        String[] sid = new String[1];
        if (!changeProps(change, "rPr", null, sid, old)) {
            return null;
        }
        Props p = st.base == null ? defaults.copy() : st.base.copy();
        if (sid[0] != null) {
            p.overlay(styleRun(sid[0]));
        }
        p.overlay(old);
        TextStyle s = style(p, st.link, st.revision);
        if (old.markup != null) {
            s = s.withMarkup(old.markup);
        }
        String charName = customCharStyle(sid[0]);
        return charName == null ? s : s.withCharStyle(charName);
    }

    private String runPropsWithStyle(XmlScanner x, Props p) throws IOException {
        // rStyle sits inside rPr with the direct properties; read both in one pass
        String styleId = null;
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("rStyle".equals(x.name)) {
                styleId = x.attr("val");
                x.skipElement();
            } else if ("rPrChange".equals(x.name)) {
                String raw = x.rawElement();
                p.change = changeMarkup(raw);
            } else if (unmodeledRunProp(x) || w14(x)) {
                String raw = x.rawElement();
                p.markup = p.markup == null ? raw : p.markup + raw;
            } else {
                Props one = new Props();
                singleRunProp(x, one);
                p.overlay(one);
            }
        }
        return styleId;
    }

    /// Run properties nothing in the model stands for, kept as markup so a save writes them
    /// back: the language, the complex script and East Asian variants, proofing and layout
    /// hints. Only names of the main namespace: the writer declares no extension namespace.
    private static final String[] UNMODELED_RUN = {"lang", "szCs", "bCs", "iCs", "noProof",
        "kern", "snapToGrid", "webHidden", "specVanish", "fitText", "cs",
        "bdr", "oMath", "rtl", "em", "effect"};

    /// Whether the element is a Word 2010 text effect (`w14:textFill`, `w14:glow`,
    /// `w14:shadow`...). Nothing in the model stands for them, so they ride in the run's
    /// markup; the prefix is what tells `w14:shadow` from the main namespace's `w:shadow`.
    private static boolean w14(XmlScanner x) {
        return x.qname != null && x.qname.startsWith("w14:");
    }

    private static boolean unmodeledRunProp(XmlScanner x) {
        if (x.qname != null && x.qname.indexOf(':') >= 0 && !x.qname.startsWith("w:")) {
            return false;
        }
        for (String n : UNMODELED_RUN) {
            if (n.equals(x.name)) {
                return true;
            }
        }
        return false;
    }

    /// Reads one property element of an rPr, the scanner on its start tag.
    private void singleRunProp(XmlScanner x, Props p) throws IOException {
        // Reuse runProps by treating the element as a one-child container: emulate with a
        // small dispatcher over the same names.
        String n = x.name;
        if (x.qname != null && x.qname.indexOf(':') >= 0 && !x.qname.startsWith("w:")) {
            x.skipElement();
            return;
        }
        if ("rFonts".equals(n)) {
            String f = x.attr("ascii") != null ? x.attr("ascii") : x.attr("hAnsi");
            String theme = x.attr("asciiTheme") != null ? x.attr("asciiTheme")
                    : x.attr("hAnsiTheme");
            if (f != null) {
                p.font = f;
            } else if (theme != null) {
                p.fontTheme = theme;
            }
        } else if ("b".equals(n)) {
            p.bold = Boolean.valueOf(onOff(x));
        } else if ("i".equals(n)) {
            p.italic = Boolean.valueOf(onOff(x));
        } else if ("u".equals(n)) {
            String v = x.attr("val");
            p.underline = Boolean.valueOf(v == null || !"none".equals(v));
            p.effect(TextStyle.DOUBLE_UNDERLINE, "double".equals(v));
        } else if ("strike".equals(n) || "dstrike".equals(n)) {
            p.strike = Boolean.valueOf(onOff(x));
            p.effect(TextStyle.DOUBLE_STRIKE, "dstrike".equals(n) && onOff(x));
        } else if ("vanish".equals(n)) {
            p.hidden = Boolean.valueOf(onOff(x));
        } else if (!effectProp(n, x, p) && "color".equals(n)) {
            String v = x.attr("val");
            p.color = v == null || "auto".equals(v) ? Integer.valueOf(TextStyle.DEFAULT.color)
                    : Integer.valueOf(hex(v, TextStyle.DEFAULT.color));
            runThemeColor(x, p);
        } else if ("sz".equals(n)) {
            int half = x.intAttr("val", 0);
            if (half > 0 && half <= 3276) {
                p.size = Float.valueOf(half / 2f);
            }
        } else if ("highlight".equals(n)) {
            highlightProp(x.attr("val"), p);
        } else if ("shd".equals(n)) {
            String fill = x.attr("fill");
            if (fill != null && !"auto".equals(fill)) {
                p.background = Integer.valueOf(hex(fill, TextStyle.NO_BACKGROUND));
                p.highlight = null;
            }
            runThemeFill(x, p);
        } else if ("vertAlign".equals(n)) {
            String v = x.attr("val");
            p.script = "superscript".equals(v) ? TextStyle.SUPERSCRIPT : "subscript".equals(v)
                    ? TextStyle.SUBSCRIPT : TextStyle.BASELINE;
        }
        x.skipElement();
    }

    private static int hex4(String s) {
        if (s == null || s.length() == 0 || s.length() > 4) {
            return -1;
        }
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) {
                return -1;
            }
            v = v * 16 + d;
        }
        return v;
    }

    /// The `w:ffData` and `w:fldData` inside the `w:fldChar` the scanner stands on, as written, or null;
    /// consumes the element.
    private static String fieldFormData(XmlScanner x) throws IOException {
        StringBuilder out = null;
        for (int e = x.next(); e != XmlScanner.END && e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            if ("ffData".equals(x.name) || "fldData".equals(x.name)) {
                // w:fldData is the field's private data (a citation manager's record), carried
                // with the begin mark as w:ffData is; the writer gives the string back verbatim
                String raw = x.rawElement();
                if (wordOnly(raw)) {
                    if (out == null) {
                        out = new StringBuilder();
                    }
                    out.append(raw);
                }
            } else {
                x.skipElement();
            }
        }
        return out == null ? null : out.toString();
    }

    /// Carries one run of the paragraph after a field code that ran past its paragraph (see
    /// [FieldMark.Span]), as read, following the field characters in it until the code's
    /// separator, or its end when it has none. A run holding text, or anything after that
    /// character, cannot be carried: the span is then given up and the runs read as any others.
    ///
    /// #### Parameters
    ///
    /// - `raw`: the run as written
    ///
    /// - `st`: the paragraph being read
    private void carryRun(String raw, ParaState st) throws IOException {
        carryRaws.add(raw);
        String kept = keptRun(raw);
        if (kept == null || raw.indexOf(":t>") >= 0 || raw.indexOf(":t ") >= 0) {
            replayCarry(st);
            return;
        }
        codeCarry.append(kept);
        String key = "fldCharType=\"";
        int i = raw.indexOf(key);
        while (i >= 0) {
            int v = i + key.length();
            int q = raw.indexOf('"', v);
            if (q < 0) {
                replayCarry(st);
                return;
            }
            String type = raw.substring(v, q);
            boolean done = false;
            boolean endDue = false;
            if ("begin".equals(type)) {
                carryDepth++;
            } else if ("end".equals(type)) {
                carryDepth--;
                done = carryDepth == 0;
            } else if ("separate".equals(type) && carryDepth == 1) {
                done = true;
                endDue = true;
            }
            if (done) {
                // nothing may follow the character in its run but the run's own close
                int close = raw.indexOf('>', q);
                int next = close < 0 ? -1 : raw.indexOf('<', close);
                while (next >= 0 && raw.startsWith("</", next)) {
                    next = raw.indexOf('<', next + 1);
                }
                if (next >= 0) {
                    replayCarry(st);
                    return;
                }
                FieldMark.Span span = carrySpan;
                st.text.append(new FieldMark(null, false, null, codeCarry.toString(), span, 1),
                        style(st.base, st.link, st.revision));
                codeCarry = null;
                carryRaws.clear();
                carrySpan = null;
                carryOwner = null;
                if (endDue) {
                    endSpan = span;
                    openFieldEnds = 1;
                    fieldEndDue = true;
                } else {
                    span.count = 2;
                }
                return;
            }
            i = raw.indexOf(key, q);
        }
    }

    /// Gives up the carried field code: the runs carried so far are read as any others, and
    /// the span, never completed, is not written.
    ///
    /// #### Parameters
    ///
    /// - `st`: the paragraph being read
    private void replayCarry(ParaState st) throws IOException {
        List<String> raws = new ArrayList<String>(carryRaws);
        codeCarry = null;
        carryRaws.clear();
        carrySpan = null;
        carryOwner = null;
        for (String raw : raws) {
            run(reread(raw), st);
        }
    }

    /// Whether `r` is a tracked deletion or a move away.
    private static boolean deleted(Revision r) {
        return r != null && (Revision.DELETE.equals(r.kind) || Revision.MOVE_FROM.equals(r.kind));
    }

    private void fieldChar(String type, ParaState st, TextStyle runStyle) {
        if ("begin".equals(type)) {
            if (st.fieldDepth == 0 && pendingField != null) {
                pendingField = null;
            }
            st.fieldDepth++;
            if (st.fieldDepth == 1) {
                st.codeXml = inMainBody || keptPart != null ? new StringBuilder() : null;
                st.beginRunClean = true;
                st.fieldBeginDeleted = deleted(st.revision);
                st.trackedCode = st.revision == null ? new StringBuilder() : null;
                st.codeTracked = false;
                st.fieldResult = false;
                st.fieldAbandoned = false;
                st.instr.setLength(0);
                st.result = null;
                st.fieldStyle = null;
            }
        } else if ("separate".equals(type)) {
            if (st.fieldDepth == 1) {
                st.codeXml = null;
                st.fieldResult = true;
                st.result = new RichText.Builder();
            }
        } else if ("end".equals(type)) {
            if (st.fieldDepth == 0) {
                // the end of a field that began in an earlier paragraph
                boolean stray = pendingField == null && openFieldEnds == 0 && !fieldEndDue;
                pendingField = null;
                if (stray) {
                    // an end with no field open anywhere (its begin was deleted): Word keeps
                    // it and ignores it, and so does this
                    st.append(new FieldMark(null, false, null), runStyle != null ? runStyle
                            : style(st.base, st.link, st.revision));
                    return;
                }
                if (openFieldEnds > 0) {
                    openFieldEnds--;
                }
                if (openFieldEnds == 0 && fieldEndDue) {
                    fieldEndDue = false;
                    FieldMark.Span span = endSpan;
                    endSpan = null;
                    if (span != null) {
                        span.count = 3;
                    }
                    // the end run keeps its own formatting (its bCs, noProof...), as read
                    st.append(span == null ? new FieldMark(null, false, null)
                            : new FieldMark(null, false, null, null, span, 2), runStyle != null
                            ? runStyle : style(st.base, st.link, st.revision));
                }
                return;
            }
            st.fieldDepth--;
            if (st.fieldDepth == 0) {
                if (!st.fieldAbandoned) {
                    RichText result = st.result == null ? RichText.EMPTY : st.result.build();
                    st.fieldDepth = 0;
                    emitField(st, st.instr.toString(), result);
                }
                st.fieldAbandoned = false;
                st.fieldResult = false;
                st.result = null;
            }
        }
    }

    // ------------------------------------------------------------------ pictures

    // A paragraph's pBdr as {sides, colour, width in eighths of a point}.
    private int[] borders(XmlScanner x) throws IOException {
        int[] out = {0, 0, 4};
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            String v = x.attr("val");
            int bit = "top".equals(n) ? Paragraph.BORDER_TOP : "bottom".equals(n) ? Paragraph.BORDER_BOTTOM
                    : "left".equals(n) || "start".equals(n) ? Paragraph.BORDER_LEFT
                    : "right".equals(n) || "end".equals(n) ? Paragraph.BORDER_RIGHT : 0;
            if (bit != 0 && v != null && !"none".equals(v) && !"nil".equals(v)) {
                out[0] |= bit;
                String c = x.attr("color");
                if (c != null && !"auto".equals(c)) {
                    out[1] = hex(c, 0);
                }
                int themed = themeRgb(x, "themeColor", "themeTint", "themeShade");
                if (themed >= 0) {
                    out[1] = themed;
                }
                out[2] = Math.max(2, Math.min(96, x.intAttr("sz", 4)));
            }
            x.skipElement();
        }
        return out;
    }

    private List<TabStop> tabs(XmlScanner x) throws IOException {
        List<TabStop> out = new ArrayList<TabStop>();
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("tab".equals(x.name) && out.size() < 64) {
                String v = x.attr("val");
                String l = x.attr("leader");
                char leader = "dot".equals(l) || "middleDot".equals(l) ? '.'
                        : "hyphen".equals(l) ? '-' : "underscore".equals(l)
                        || "heavy".equals(l) ? '_' : 0;
                if (v != null && !"clear".equals(v) && !"bar".equals(v)) {
                    String a = "end".equals(v) ? TabStop.RIGHT : "start".equals(v)
                            ? TabStop.LEFT : v;
                    out.add(new TabStop(twips(x.attr("pos"), 0), a, leader));
                }
            }
            x.skipElement();
        }
        return out;
    }

    private boolean inMainBody;
    private String bodyNamespaces = "";
    // the main part's declarations, restored after a header or footer is read
    private String mainNamespaces = "";
    // the file name of the header or footer part being read, when its drawings are kept as
    // read (see #keptPartName); null in the main part
    private String keptPart;

    /// Prefixes a kept run's relationship ids carry, so the package step can tell them from the
    /// writer's own and copy the source relationship each one names.
    static final String KEPT_ID = "rIdCn1K";

    /// The name a header or footer part's kept relationship ids carry after [#KEPT_ID], so the
    /// package step finds the source part whose relationships they name: the part's file name,
    /// when it sits beside the main part and is spelled with nothing an id cannot hold. Null
    /// otherwise, which leaves that part's drawings to the model.
    private String keptPartName(String part) {
        int slash = part.lastIndexOf('/');
        int mainSlash = main.lastIndexOf('/');
        if (slash != mainSlash || !part.regionMatches(0, main, 0, slash + 1)
                || !part.endsWith(".xml")) {
            return null;
        }
        String name = part.substring(slash + 1);
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '.'
                    || c == '_')) {
                return null;
            }
        }
        return name;
    }

    /// `raw`, read again from its start tag, for a reader that consumes one element.
    /// Adds a code run of the open field to its tracked code, or gives the tracked code up for a
    /// run it could not be written back from (a nested field, markup of another namespace).
    private static void trackCodeRun(ParaState st, String raw) {
        if (st.trackedCode == null) {
            return;
        }
        if (raw.indexOf("fldChar") < 0) {
            if (wordOnly(raw)) {
                st.trackedCode.append(raw);
            } else {
                st.trackedCode = null;
            }
        } else if (raw.indexOf("\"separate\"") < 0) {
            st.trackedCode = null;
        }
    }

    private static XmlScanner reread(String raw) throws IOException {
        XmlScanner s = new XmlScanner(new ByteArrayInputStream(StringUtil.getBytes(raw)));
        s.next();
        return s;
    }

    /// The `xmlns:` declarations of the element `x` stands on, as attribute text.
    private static String rootNamespaces(XmlScanner x) {
        StringBuilder ns = new StringBuilder();
        for (int i = 0; i < x.attrCount(); i++) {
            String a = x.attrName(i);
            if (a.startsWith("xmlns:") && a.indexOf('"') < 0) {
                ns.append(' ').append(a).append("=\"").append(attrEsc(x.attrValue(i))).append('"');
            }
        }
        return ns.toString();
    }

    private static String attrEsc(String v) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '&') {
                b.append("&amp;");
            } else if (c == '<') {
                b.append("&lt;");
            } else if (c == '"') {
                b.append("&quot;");
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /// Run content kept as read: the document's namespace declarations added to its root
    /// (those it does not make itself) and every `r:` relationship id, and VML's `o:relid`,
    /// prefixed with [#KEPT_ID]; null when it has none of the shape of an element.
    private String keptRun(String raw) {
        int end = raw.indexOf('>');
        int sp = raw.indexOf(' ');
        if (!raw.startsWith("<") || end < 0) {
            return null;
        }
        int nameEnd = sp > 0 && sp < end ? sp : raw.charAt(end - 1) == '/' ? end - 1 : end;
        String tag = raw.substring(0, end);
        StringBuilder decl = new StringBuilder();
        int i = 0;
        while (i < bodyNamespaces.length()) {
            int next = bodyNamespaces.indexOf(" xmlns:", i + 1);
            String one = next < 0 ? bodyNamespaces.substring(i) : bodyNamespaces.substring(i, next);
            int eq = one.indexOf('=');
            if (eq > 0 && tag.indexOf(one.substring(0, eq + 1)) < 0) {
                decl.append(one);
            }
            i = next < 0 ? bodyNamespaces.length() : next;
        }
        StringBuilder b = new StringBuilder(raw.length() + decl.length() + 64);
        b.append(raw, 0, nameEnd).append(decl);
        int at = nameEnd;
        while (true) {
            int r = raw.indexOf(" r:", at);
            int o = raw.indexOf(" o:relid=\"", at);
            int hit = r < 0 ? o : o < 0 ? r : Math.min(r, o);
            if (hit < 0) {
                break;
            }
            int q = raw.indexOf("=\"", hit);
            int gt = raw.indexOf('>', hit);
            int name = raw.indexOf(' ', hit + 1);
            if (q < 0 || (gt >= 0 && gt < q) || (name >= 0 && name < q)) {
                b.append(raw, at, hit + 1);
                at = hit + 1;
                continue;
            }
            b.append(raw, at, q + 2).append(KEPT_ID);
            if (keptPart != null) {
                b.append(keptPart).append('-');
            }
            at = q + 2;
        }
        return b.append(raw, at, raw.length()).toString();
    }

    /// `pic` carrying `raw` as its kept markup. A drawing the model cannot show at all (a VML
    /// line, a background shape) becomes an empty floating shape that only carries it, so a
    /// save writes it back instead of dropping it.
    private Picture kept(Picture pic, String raw) {
        if (raw == null) {
            return pic;
        }
        String run = keptRun(raw);
        if (run == null) {
            return pic;
        }
        Picture p = pic;
        if (p == null) {
            DrawingShape empty = new DrawingShape("rect", -1, -1, 0, "", 0, -1, 12, false,
                    DrawingShape.MIDDLE, false, false);
            p = Picture.shape(ids.next('i'), empty, 1, 1).withWrap(Picture.IN_FRONT,
                    Picture.LEFT, 0, 0);
        }
        p.runXml = run;
        return p;
    }

    private Picture alternate(XmlScanner x) throws IOException {
        Picture pic = null;
        int depth = 1;
        while (depth > 0) {
            int e = x.next();
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e == XmlScanner.END) {
                depth--;
            } else if (e == XmlScanner.START) {
                boolean textless = pic == null || pic.shape != null && pic.shape.text.length() == 0
                        && pic.shape.graphic == null;
                if ("Fallback".equals(x.name) && !textless || pic != null && "drawing".equals(x.name)) {
                    x.skipElement();
                } else if ("drawing".equals(x.name)) {
                    pic = drawing(x);
                } else if ("pict".equals(x.name)) {
                    // the choice gave no text box this reader shows (a group or canvas with
                    // none of wps's): the VML fallback's v:textbox stands in
                    Picture v = vml(x);
                    if (v != null && (pic == null || v.shape != null)) {
                        pic = v;
                    }
                } else {
                    depth++;
                }
            }
        }
        return pic;
    }

    /// What a wps:wsp in a drawing says, read as the drawing streams by.
    static final class ShapeState {
        boolean found;
        boolean done;
        int wspDepth;
        boolean textBox;
        String geometry = "rect";
        int fill = -2;
        int line = -2;
        float lineWidth = 0.75f;
        int lineDepth;
        int effectDepth;
        boolean inText;
        int paragraphs;
        final StringBuilder text = new StringBuilder(); // NOPMD AvoidStringBufferField - lives for one drawing
        int textColor = -2;
        float textSize = 12;
        boolean bold;
        String anchor = DrawingShape.TOP;
        boolean shadow;
        String extra;
        DocTheme theme = DocTheme.OFFICE;
        String warp = DrawingShape.NO_WARP;
        int vert;
        // the first w:bidi inside the text box: the box's reading direction
        int textDirection;
        // the box's w:txbxContent read as blocks, and the chain of linked boxes it is in
        List<Block> content;
        String chainId;
        int chainSeq;
        // a wpg:wgp: its depth, its own and its children's frame (off, ext, chOff, chExt in
        // EMUs), the members read so far with their boxes, and the member being read
        int groupDepth;
        final double[] groupFrame = new double[8];
        final List<ShapeState> members = new ArrayList<ShapeState>();
        final List<double[]> memberBoxes = new ArrayList<double[]>();
        ShapeState member;
        int memberDepth;
        int memberXfrmDepth;
        double[] memberBox;

        void end(int depth) {
            if (groupDepth > 0) {
                if (member != null) {
                    member.end(depth);
                    if (depth < memberXfrmDepth) {
                        memberXfrmDepth = 0;
                    }
                    if (depth < memberDepth) {
                        members.add(member);
                        memberBoxes.add(memberBox);
                        member = null;
                    }
                }
                if (depth < groupDepth) {
                    groupDepth = -1;
                    done = true;
                }
                return;
            }
            if (found && depth < wspDepth) {
                // a group's later members only draw SmartArt, a chart or ink for other apps
                done = true;
            }
            if (depth < lineDepth) {
                lineDepth = 0;
            }
            if (depth < effectDepth) {
                effectDepth = 0;
            }
        }

        // true when the element's text was consumed
        boolean start(XmlScanner x, int depth) throws IOException {
            String n = x.name;
            if (done) {
                return false;
            } else if ("wgp".equals(n) && !found && groupDepth == 0) {
                groupDepth = depth;
                return false;
            } else if (groupDepth > 0) {
                return groupStart(x, depth);
            } else if ("wsp".equals(n)) {
                found = true;
                wspDepth = depth;
            } else if (!found) {
                return false;
            } else if ("cn1drawing".equals(n)) {
                extra = x.attr("v");
            } else if ("cNvSpPr".equals(n)) {
                textBox = onOffAttr(x.attr("txBox"));
            } else if ("prstGeom".equals(n) && x.attr("prst") != null) {
                geometry = x.attr("prst");
            } else if ("ln".equals(n) && !inText) {
                lineDepth = depth;
                lineWidth = (float) (x.doubleAttr("w", 9525) / 12700);
            } else if ("effectLst".equals(n)) {
                effectDepth = depth;
            } else if ("outerShdw".equals(n)) {
                shadow = true;
            } else if ("noFill".equals(n) && !inText) {
                if (lineDepth > 0) {
                    line = -1;
                } else if (effectDepth == 0 && fill == -2) {
                    fill = -1;
                }
            } else if ("srgbClr".equals(n) && !inText && effectDepth == 0) {
                int c = DrawingShape.parseHex(x.attr("val"), -2);
                if (lineDepth > 0) {
                    line = c;
                } else if (fill == -2) {
                    fill = c;
                }
            } else if ("schemeClr".equals(n) && !inText && effectDepth == 0) {
                // a colour the theme names: resolved against the document's own palette
                int c = theme.schemeColor(x.attr("val"));
                if (c < 0) {
                    c = -2;
                }
                if (lineDepth > 0) {
                    line = c;
                } else if (fill == -2) {
                    fill = c;
                }
            } else if ("txbx".equals(n) && x.attr("id") != null && chainId == null) {
                // the first box of a chain names it; the others are wps:linkedTxbx
                chainId = x.attr("id");
            } else if ("linkedTxbx".equals(n)) {
                chainId = x.attr("id");
                chainSeq = (int) x.doubleAttr("seq", 1);
                textBox = true;
            } else if ("txbxContent".equals(n)) {
                inText = true;
            } else if (inText && "p".equals(n)) {
                if (paragraphs > 0) {
                    text.append('\n');
                }
                paragraphs++;
            } else if (inText && "t".equals(n)) {
                text.append(x.elementText());
                return true;
            } else if (inText && "color".equals(n) && textColor == -2) {
                textColor = DrawingShape.parseHex(x.attr("val"), -2);
            } else if (inText && "sz".equals(n)) {
                textSize = (float) (x.doubleAttr("val", 24) / 2);
            } else if (inText && "bidi".equals(n) && textDirection == Paragraph.DIRECTION_INHERIT) {
                String v = x.attr("val");
                textDirection = v == null || onOffAttr(v) ? Paragraph.DIRECTION_RTL : Paragraph.DIRECTION_LTR;
            } else if (inText && "b".equals(n)) {
                String v = x.attr("val");
                bold = v == null || onOffAttr(v);
            } else if ("prstTxWarp".equals(n)) {
                warp = DrawingShape.warpOf(x.attr("prst"));
            } else if ("bodyPr".equals(n)) {
                String a = x.attr("anchor");
                anchor = "ctr".equals(a) ? DrawingShape.MIDDLE : "b".equals(a)
                        ? DrawingShape.BOTTOM : DrawingShape.TOP;
                String v = x.attr("vert");
                vert = "vert270".equals(v) ? 2 : "vert".equals(v) || "eaVert".equals(v)
                        || "wordArtVertRtl".equals(v) ? 1 : 0;
            }
            return false;
        }

        // an element inside a group: a member's frame and contents, or the group's own frame
        private boolean groupStart(XmlScanner x, int depth) throws IOException {
            String n = x.name;
            if (member == null) {
                if ("wsp".equals(n)) {
                    found = true;
                    member = new ShapeState();
                    member.theme = theme;
                    memberDepth = depth;
                    memberBox = new double[5];
                    return member.start(x, depth);
                }
                int k = "off".equals(n) ? 0 : "ext".equals(n) ? 2 : "chOff".equals(n) ? 4
                        : "chExt".equals(n) ? 6 : -1;
                if (k >= 0) {
                    boolean ext = k == 2 || k == 6;
                    groupFrame[k] = x.doubleAttr(ext ? "cx" : "x", 0);
                    groupFrame[k + 1] = x.doubleAttr(ext ? "cy" : "y", 0);
                }
                return false;
            }
            if ("xfrm".equals(n) && memberXfrmDepth == 0 && !member.inText) {
                memberXfrmDepth = depth;
                memberBox[4] = x.doubleAttr("rot", 0);
            } else if (memberXfrmDepth > 0 && "off".equals(n)) {
                memberBox[0] = x.doubleAttr("x", 0);
                memberBox[1] = x.doubleAttr("y", 0);
            } else if (memberXfrmDepth > 0 && "ext".equals(n)) {
                memberBox[2] = x.doubleAttr("cx", 0);
                memberBox[3] = x.doubleAttr("cy", 0);
            }
            return member.start(x, depth);
        }

        // the shape a txbxContent being read belongs to: the group member being read, if any
        ShapeState textTarget() {
            return member != null ? member.textTarget() : this;
        }

        DrawingShape shape() {
            DrawingShape s = plainShape();
            if (members.isEmpty() && content != null && !content.isEmpty()) {
                s = s.withContent(content);
            }
            return chainId != null && members.isEmpty() ? s.withChain(chainId, chainSeq) : s;
        }

        private DrawingShape plainShape() {
            if (!members.isEmpty()) {
                ShapeState lead = members.get(0);
                if (lead.extra != null || members.size() < 2) {
                    // a Codename One drawing carries its source on its first member
                    return lead.shape();
                }
                return groupShape();
            }
            DrawingShape base = textBox ? DrawingShape.textBox("") : DrawingShape.of(geometry);
            DrawingShape out = new DrawingShape(geometry, fill == -2 ? base.fill : fill,
                    line == -2 ? base.line : line, lineWidth, text.toString(),
                    textColor == -2 ? base.textColor : textColor, -1, textSize, bold, anchor,
                    shadow, textBox).withWarp(warp).withTextDirection(textDirection);
            DrawingShape turned = vert == 2 ? out.withUpwardText() : vert == 1 ? out.withVerticalText(true) : out;
            return turned.withExtra(extra);
        }

        // a group Word wrote: each member placed in the group's frame, children's coordinates
        // mapped through chOff and chExt
        private DrawingShape groupShape() {
            double sx = groupFrame[6] > 0 ? groupFrame[2] / groupFrame[6] : 1;
            double sy = groupFrame[7] > 0 ? groupFrame[3] / groupFrame[7] : 1;
            List<DrawingShape> shapes = new ArrayList<DrawingShape>();
            List<Float> boxes = new ArrayList<Float>();
            for (int i = 0; i < members.size(); i++) {
                double[] b = memberBoxes.get(i);
                float w = (float) (b[2] * sx / 12700);
                float h = (float) (b[3] * sy / 12700);
                if (w <= 0 || h <= 0) {
                    continue;
                }
                shapes.add(members.get(i).shape().withRotation((int) Math.round(b[4] / 60000)));
                boxes.add(Float.valueOf((float) ((b[0] - groupFrame[4]) * sx / 12700)));
                boxes.add(Float.valueOf((float) ((b[1] - groupFrame[5]) * sy / 12700)));
                boxes.add(Float.valueOf(w));
                boxes.add(Float.valueOf(h));
            }
            if (shapes.size() < 2) {
                return shapes.isEmpty() ? members.get(0).shape() : shapes.get(0);
            }
            float[] f = new float[boxes.size()];
            for (int i = 0; i < f.length; i++) {
                f[i] = boxes.get(i).floatValue();
            }
            return DrawingShape.of(DrawingGraphic.group(shapes.toArray(new DrawingShape[0]), f));
        }
    }

    // the hyperlink the last drawing read carries on itself, or null
    private String drawingLink;

    // reads a w:txbxContent, which arrives in the middle of a run of the paragraph around the
    // drawing: the state that paragraph is building is set aside while the box is read
    private List<Block> textBoxContent(XmlScanner x) throws IOException {
        boolean savedSection = sectionPending;
        ParaState savedField = pendingField;
        List<String> savedRaws = new ArrayList<String>(carryRaws);
        int savedDepth = carryDepth;
        ParaState savedOwner = carryOwner;
        FieldMark.Span savedSpan = carrySpan;
        FieldMark.Span savedEnd = endSpan;
        List<String> savedPerms = new ArrayList<String>(blockPerms);
        List<String> savedMarks = new ArrayList<String>(blockBookmarks);
        RichText savedDrop = pendingDropCap;
        int savedDropLines = pendingDropLines;
        boolean savedDropMargin = pendingDropMargin;
        String savedLink = drawingLink;
        carryRaws.clear();
        carryDepth = 0;
        carryOwner = null;
        carrySpan = null;
        endSpan = null;
        pendingField = null;
        pendingDropCap = null;
        blockPerms.clear();
        blockBookmarks.clear();
        List<Block> out = new ArrayList<Block>();
        try {
            content(x, out, false);
            flushPermissions(out);
        } finally {
            sectionPending = savedSection;
            pendingField = savedField;
            carryRaws.clear();
            carryRaws.addAll(savedRaws);
            carryDepth = savedDepth;
            carryOwner = savedOwner;
            carrySpan = savedSpan;
            endSpan = savedEnd;
            blockPerms.clear();
            blockPerms.addAll(savedPerms);
            blockBookmarks.clear();
            blockBookmarks.addAll(savedMarks);
            pendingDropCap = savedDrop;
            pendingDropLines = savedDropLines;
            pendingDropMargin = savedDropMargin;
            drawingLink = savedLink;
        }
        return out;
    }

    // the shape's own text look, which a plain-text reader of the box still shows: the colour,
    // size, weight and direction of the first run and paragraph
    private static void firstLook(ShapeState s, List<Block> inner) {
        for (Block b : inner) {
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                if (p.text.length() > 0) {
                    TextStyle st = p.text.styleAt(0);
                    if (s.textColor == -2) {
                        s.textColor = st.color & 0xffffff;
                    }
                    s.textSize = st.size;
                    s.bold = st.bold;
                }
                if (s.textDirection == Paragraph.DIRECTION_INHERIT) {
                    s.textDirection = p.direction();
                }
                return;
            }
        }
    }

    private Picture drawing(XmlScanner x) throws IOException {
        ShapeState shape = new ShapeState();
        shape.theme = docTheme;
        float w = 0;
        float h = 0;
        String alt = null;
        String embed = null;
        String[] diagram = null;
        String chartId = null;
        String wrap = null;
        String align = Picture.LEFT;
        float offsetY = 0;
        float offsetX = Float.NaN;
        float distance = 0;
        boolean behind = false;
        String positioning = null;
        PictureFormatXml.DocxState look = new PictureFormatXml.DocxState();
        String effectExtent = null;
        String frameLocks = null;
        int depth = 1;
        while (depth > 0) {
            int e = x.next();
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e == XmlScanner.END) {
                depth--;
                shape.end(depth);
                continue;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            depth++;
            String n = x.name;
            if ("txbxContent".equals(n)) {
                // the text box's own blocks, read like the body's: formatting, lists, tables
                ShapeState target = shape.textTarget();
                target.start(x, depth);
                List<Block> inner = textBoxContent(x);
                target.inText = false;
                target.content = inner;
                StringBuilder t = new StringBuilder();
                for (int i = 0; i < inner.size(); i++) {
                    if (i > 0) {
                        t.append('\n');
                    }
                    Document.appendPlainText(t, inner.get(i));
                }
                target.text.setLength(0);
                target.text.append(t);
                firstLook(target, inner);
                depth--;
                continue;
            }
            if (shape.start(x, depth)) {
                depth--;
                continue;
            }
            look.start(x);
            if (("effectExtent".equals(n) || "cNvGraphicFramePr".equals(n))
                    && x.qname != null && x.qname.startsWith("wp:")) {
                String raw = x.rawElement();
                depth--;
                raw = prefixesOnly(raw);
                if (raw != null) {
                    if ("effectExtent".equals(n)) {
                        effectExtent = raw;
                    } else {
                        frameLocks = raw;
                    }
                }
                continue;
            }
            if ("anchor".equals(n) && wrap == null) {
                wrap = Picture.IN_FRONT;
                behind = onOffAttr(x.attr("behindDoc"));
                distance = (float) (Math.max(x.doubleAttr("distL", 0), x.doubleAttr("distR", 0))
                        / 12700);
            } else if ("wrapSquare".equals(n) || "wrapTight".equals(n)
                    || "wrapThrough".equals(n)) {
                wrap = Picture.SQUARE;
            } else if ("wrapTopAndBottom".equals(n)) {
                wrap = Picture.TOP_BOTTOM;
            } else if ("wrapNone".equals(n)) {
                wrap = behind ? Picture.BEHIND : Picture.IN_FRONT;
            } else if ("positionH".equals(n) || "positionV".equals(n)) {
                positioning = n;
            } else if ("align".equals(n) && "positionH".equals(positioning)) {
                String v = x.elementText();
                depth--;
                align = "right".equals(v) || "outside".equals(v) ? Picture.RIGHT
                        : "center".equals(v) ? Picture.CENTER : Picture.LEFT;
            } else if ("posOffset".equals(n) && "positionH".equals(positioning)) {
                String v = x.elementText();
                depth--;
                try {
                    offsetX = (float) (Double.parseDouble(v.trim()) / 12700);
                } catch (NumberFormatException ignored) {
                    offsetX = Float.NaN;
                }
            } else if ("posOffset".equals(n) && "positionV".equals(positioning)) {
                String v = x.elementText();
                depth--;
                try {
                    offsetY = (float) (Double.parseDouble(v.trim()) / 12700);
                } catch (NumberFormatException ignored) {
                    offsetY = 0;
                }
            }
            if ("extent".equals(x.name) && w == 0) {
                w = (float) (x.doubleAttr("cx", 0) / 12700);
                h = (float) (x.doubleAttr("cy", 0) / 12700);
            } else if ("docPr".equals(x.name)) {
                alt = x.attr("descr");
                if (alt == null || alt.length() == 0) {
                    alt = x.attr("title");
                }
            } else if ("hlinkClick".equals(x.name) && drawingLink == null) {
                // a hyperlink on the drawing itself (wp:docPr/a:hlinkClick), which Word writes
                // for a linked shape or picture instead of a w:hyperlink around the run
                String[] rel = x.attr("id") == null ? null : rels.get(x.attr("id"));
                if (rel != null && "1".equals(rel[2]) && rel[1].length() > 0) {
                    drawingLink = rel[1];
                }
            } else if ("blip".equals(x.name) && embed == null) {
                embed = x.attr("embed");
                if (embed == null) {
                    // a linked picture: the relationship is external
                    embed = x.attr("link");
                }
            } else if ("chart".equals(x.name) && chartId == null && x.attr("id") != null
                    && "c:chart".equals(x.qname)) {
                chartId = x.attr("id");
            } else if ("relIds".equals(x.name) && diagram == null) {
                diagram = new String[] {x.attr("dm"), x.attr("lo"), x.attr("qs"), x.attr("cs")};
            }
        }
        if (diagram != null && !shape.found && w > 0 && h > 0) {
            Picture art = smartArt(diagram, w, h, alt);
            if (art != null) {
                art = art.withFormat(look.format());
                art.effectExtentXml = effectExtent;
                art.frameLocksXml = frameLocks;
                return art;
            }
        }
        Picture read = chartId != null && diagram == null && !shape.found && w > 0 && h > 0
                ? chart(chartId, w, h, alt) : null;
        Picture pic = read != null ? read : shape.found && w > 0 && h > 0
                ? Picture.shape(ids.next('i'), shape.shape(), w, h).withWrap(Picture.INLINE,
                        Picture.LEFT, 0, 0).withDescription(alt)
                : picture(embed, w, h, alt);
        if (pic != null && wrap != null) {
            if (Picture.IN_FRONT.equals(wrap) && behind) {
                wrap = Picture.BEHIND;
            }
            pic = pic.withWrap(wrap, align, offsetY, distance).withOffsetX(offsetX);
        }
        if (pic == null) {
            return null;
        }
        pic = pic.withFormat(look.format());
        pic.effectExtentXml = effectExtent;
        pic.frameLocksXml = frameLocks;
        return pic;
    }

    private static final String DRAWINGML_NS =
            " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"";

    /// `raw` without a redundant DrawingML declaration when every element of it is in the `wp:`
    /// or `a:` namespace, the two prefixes the writer declares, so it can be written back as it
    /// was read; null otherwise.
    private static String prefixesOnly(String raw) {
        int ns = raw.indexOf(DRAWINGML_NS);
        while (ns >= 0) {
            raw = raw.substring(0, ns) + raw.substring(ns + DRAWINGML_NS.length());
            ns = raw.indexOf(DRAWINGML_NS);
        }
        for (int i = raw.indexOf('<'); i >= 0; i = raw.indexOf('<', i + 1)) {
            int s = i + 1 < raw.length() && raw.charAt(i + 1) == '/' ? i + 2 : i + 1;
            if (!raw.startsWith("wp:", s) && !raw.startsWith("a:", s)) {
                return null;
            }
        }
        return raw.indexOf("xmlns") < 0 ? raw : null;
    }

    // a chart part (c:chartSpace), read by the reader every editor shares into an editable
    // chart graphic
    private Picture chart(String id, float w, float h, String alt) throws IOException {
        String[] rel = rels.get(id);
        byte[] part = rel == null || rel[2].length() > 0 ? null : this.parts.get(rel[1]);
        ChartSpec spec = part == null ? null : ChartXml.readSpec(part);
        if (spec == null) {
            return null;
        }
        return Picture.shape(ids.next('i'), DrawingShape.of(DrawingGraphic.fromChartSpec(spec)), w, h)
                .withWrap(Picture.INLINE, Picture.LEFT, 0, 0).withDescription(alt);
    }

    // SmartArt: the data model and its companions by relationship id, the drawing part by the
    // data model's dsp:dataModelExt, or by the one diagramDrawing relationship there is
    private Picture smartArt(String[] ids, float w, float h, String alt) throws IOException {
        byte[][] parts = new byte[5][];
        for (int i = 0; i < 4; i++) {
            String[] rel = ids[i] == null ? null : rels.get(ids[i]);
            parts[i] = rel == null || rel[2].length() > 0 ? null : this.parts.get(rel[1]);
        }
        String drawingId = null;
        if (parts[0] != null) {
            XmlScanner x = new XmlScanner(new ByteArrayInputStream(parts[0]), budget);
            for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
                if (e == XmlScanner.START && "dataModelExt".equals(x.name)) {
                    drawingId = x.attr("relId");
                    break;
                }
            }
        }
        String[] rel = drawingId == null ? null : rels.get(drawingId);
        parts[4] = rel == null || rel[2].length() > 0 ? null : this.parts.get(rel[1]);
        SmartArtParts read = SmartArtParts.read(parts, budget);
        if (read == null) {
            return null;
        }
        DrawingGraphic g = read.graphic;
        g.docxParts = read;
        return Picture.shape(this.ids.next('i'), DrawingShape.of(g), w, h)
                .withWrap(Picture.INLINE, Picture.LEFT, 0, 0).withDescription(alt);
    }

    private Picture vml(XmlScanner x) throws IOException {
        String embed = null;
        List<Block> boxText = null;
        float w = 0;
        float h = 0;
        int depth = 1;
        while (depth > 0) {
            int e = x.next();
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e == XmlScanner.END) {
                depth--;
                continue;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            depth++;
            if ("shape".equals(x.name) && x.attr("style") != null) {
                String style = x.attr("style");
                w = cssPoints(style, "width");
                h = cssPoints(style, "height");
            } else if ("imagedata".equals(x.name) && embed == null) {
                embed = x.attr("id");
            } else if ("txbxContent".equals(x.name) && boxText == null) {
                // a v:textbox: the text box a drawing reader without wps reads
                boxText = textBoxContent(x);
                depth--;
            }
        }
        if (embed == null && boxText != null) {
            StringBuilder t = new StringBuilder();
            for (int i = 0; i < boxText.size(); i++) {
                if (i > 0) {
                    t.append('\n');
                }
                Document.appendPlainText(t, boxText.get(i));
            }
            if (Float.isNaN(w) || Float.isNaN(h) || w <= 0 || h <= 0 || w > 20000 || h > 20000) {
                w = 144;
                h = 72;
            }
            return Picture.shape(ids.next('i'), DrawingShape.textBox(t.toString()).withContent(boxText), w, h)
                    .withWrap(Picture.IN_FRONT, Picture.LEFT, 0, 0);
        }
        return picture(embed, w, h, null);
    }

    private static float cssPoints(String style, String key) {
        int i = style.indexOf(key + ":");
        if (i < 0) {
            return 0;
        }
        int end = style.indexOf(';', i);
        String v = (end < 0 ? style.substring(i + key.length() + 1)
                : style.substring(i + key.length() + 1, end)).trim();
        float scale = 1;
        if (v.endsWith("pt")) {
            v = v.substring(0, v.length() - 2);
        } else if (v.endsWith("in")) {
            v = v.substring(0, v.length() - 2);
            scale = 72;
        } else if (v.endsWith("px")) {
            v = v.substring(0, v.length() - 2);
            scale = 0.75f;
        }
        try {
            return Float.parseFloat(v) * scale;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private Picture picture(String rid, float w, float h, String alt) {
        String[] rel = rid == null ? null : rels.get(rid);
        if (rel == null) {
            return null;
        }
        if (Float.isNaN(w) || Float.isNaN(h) || w <= 0 || h <= 0 || w > 20000 || h > 20000) {
            w = 100;
            h = 100;
        }
        if (rel[2].length() > 0) {
            // r:link: an image outside the package, kept as a link to it
            return rel[1].length() == 0 ? null
                    : Picture.linked(ids.next('i'), rel[1], w, h, alt == null ? "" : alt);
        }
        byte[] data = parts.get(rel[1]);
        if (data == null || data.length == 0) {
            return null;
        }
        if (Float.isNaN(w) || Float.isNaN(h) || w <= 0 || h <= 0 || w > 20000 || h > 20000) {
            w = 100;
            h = 100;
        }
        return new Picture(ids.next('i'), data, null, w, h, alt);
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

    private Table readTable(XmlScanner x) throws IOException {
        String id = ids.next('t');
        List<List<List<Block>>> rows = new ArrayList<List<List<Block>>>();
        // per row, per grid column: 0 = own cell, 1 = covered horizontally, 2 = vMerge continue
        List<int[]> spans = new ArrayList<int[]>();
        List<int[]> kinds = new ArrayList<int[]>();
        int headerRows = 0;
        boolean headerRun = true;
        List<Float> grid = new ArrayList<Float>();
        String gridChange = "";
        List<List<Table.CellFormat>> formats = new ArrayList<List<Table.CellFormat>>();
        List<Float> heights = new ArrayList<Float>();
        List<String> rowMarkup = new ArrayList<String>();
        List<Revision> rowRevisions = new ArrayList<Revision>();
        boolean anyRowMarkup = false;
        List<Integer> rowBefore = new ArrayList<Integer>();
        List<String> rowBeforeWidth = new ArrayList<String>();
        boolean anyBefore = false;
        String[] props = {"", "", "", "", "", "", ""};
        int look = Table.LOOK_DEFAULT;
        // rows a content control or custom XML wraps are rows of the table all the same: the
        // scan steps into the wrapper and counts it out again rather than skipping its rows
        int wrapped = 0;
        // the row-level content controls being read, outermost first (see Table.withRowWrap),
        // one entry per control; wrapNames is every wrapper open around the rows, by name
        List<StringBuilder> rowSdt = new ArrayList<StringBuilder>();
        List<String> wrapNames = new ArrayList<String>();
        int rowSdts = 0;
        List<String> rowWrap = new ArrayList<String>();
        boolean anyRowWrap = false;
        for (int e = x.next(); e != XmlScanner.END || wrapped > 0; e = x.next()) {
            if (e == XmlScanner.END) {
                wrapped--;
                String closed = wrapNames.remove(wrapNames.size() - 1);
                if ("sdt".equals(closed) && !rowSdt.isEmpty()) {
                    rowSdt.remove(rowSdt.size() - 1);
                }
                continue;
            }
            if (e == XmlScanner.EOF) {
                throw new IOException("The Word document is truncated");
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if (rowWrapper(x.name)) {
                if ("sdt".equals(x.name)) {
                    StringBuilder level = new StringBuilder();
                    rowSdts++;
                    level.append(rowSdts).append('\n');
                    rowSdt.add(level);
                }
                wrapNames.add(x.name);
                wrapped++;
                continue;
            }
            if (wrapped > 0 && "sdt".equals(wrapNames.get(wrapped - 1)) && !rowSdt.isEmpty()
                    && ("sdtPr".equals(x.name) || "sdtEndPr".equals(x.name))) {
                // properties in any namespace: those Word's schema does not name are kept with
                // the root's declarations, as run content is
                String raw = x.rawElement();
                String piece = wordOnly(raw) ? raw
                        : inMainBody || keptPart != null ? keptRun(raw) : null;
                if (piece != null) {
                    rowSdt.get(rowSdt.size() - 1).append(piece);
                }
                continue;
            }
            if ("tblGrid".equals(x.name)) {
                // its own loop: the scan of the table ends at the first END it is handed
                for (int g = x.next(); g != XmlScanner.END && g != XmlScanner.EOF; g = x.next()) {
                    if (g == XmlScanner.START) {
                        if ("gridCol".equals(x.name) && grid.size() < MAX_COLUMNS) {
                            grid.add(Float.valueOf(x.intAttr("w", 0) / 20f));
                        } else if ("tblGridChange".equals(x.name)) {
                            // the grid as it was before a tracked change: kept as markup
                            String raw = x.rawElement();
                            if (wordOnly(raw)) {
                                gridChange = raw;
                            }
                            continue;
                        }
                        x.skipElement();
                    }
                }
                continue;
            }
            if ("tblPr".equals(x.name)) {
                look = tableProperties(x, props, look);
                continue;
            }
            if (!"tr".equals(x.name)) {
                x.skipElement();
                continue;
            }
            if (rows.size() >= MAX_ROWS) {
                x.skipElement();
                continue;
            }
            List<List<Block>> row = new ArrayList<List<Block>>();
            int[] span = new int[MAX_COLUMNS];
            int[] kind = new int[MAX_COLUMNS];
            boolean header = false;
            float height = 0;
            StringBuilder kept = null;
            Revision rowRevision = null;
            int skipped = 0;
            String beforeWidth = "";
            List<Table.CellFormat> rowFormats = new ArrayList<Table.CellFormat>();
            int col = 0;
            int cellsWrapped = 0;
            // a content control around a single cell of the row: its properties as written,
            // the cells read inside it, the first one's index and its format unwrapped
            StringBuilder wrapHead = null;
            int wrapCells = 0;
            int wrapFirst = -1;
            boolean wrapBad = false;
            Table.CellFormat wrapWas = null;
            for (int f = x.next(); f != XmlScanner.END || cellsWrapped > 0; f = x.next()) {
                if (f == XmlScanner.END) {
                    cellsWrapped--;
                    if (wrapHead != null && cellsWrapped == 0) {
                        if (wrapCells != 1 && wrapFirst >= 0) {
                            // one control around several cells is read as plain cells
                            for (int k = wrapFirst; k < rowFormats.size(); k++) {
                                if (rowFormats.get(k).docxWrapper != null) {
                                    rowFormats.set(k, wrapWas);
                                }
                            }
                        }
                        wrapHead = null;
                    }
                    continue;
                }
                if (f == XmlScanner.EOF) {
                    throw new IOException("The Word document is truncated");
                }
                if (f != XmlScanner.START) {
                    continue;
                }
                if (rowWrapper(x.name)) {
                    // cells inside a content control: read as cells of the row
                    if ("sdt".equals(x.name) && cellsWrapped == 0) {
                        wrapHead = new StringBuilder();
                        wrapCells = 0;
                        wrapFirst = -1;
                        wrapBad = false;
                    } else if (wrapHead != null && wrapCells == 0) {
                        if ("sdt".equals(x.name)) {
                            // a control nested in it (a check box in a group): kept inside
                            wrapHead.append(Table.CellFormat.NESTED_SDT);
                        } else if (!"sdtContent".equals(x.name)) {
                            wrapBad = true;
                        }
                    }
                    cellsWrapped++;
                    continue;
                }
                if (wrapHead != null && wrapCells == 0
                        && ("sdtPr".equals(x.name) || "sdtEndPr".equals(x.name))) {
                    String raw = x.rawElement();
                    String piece = wordOnly(raw) ? raw
                            : inMainBody || keptPart != null ? keptRun(raw) : null;
                    if (piece == null) {
                        wrapBad = true;
                    } else {
                        wrapHead.append(piece);
                    }
                    continue;
                }
                if ("tblPrEx".equals(x.name)) {
                    // the row's table property exceptions (its own borders, cell margins):
                    // nothing in the model stands for them, so they ride first in the row's
                    // markup, where the writer finds them and puts them back before trPr
                    String raw = x.rawElement();
                    if (wordOnly(raw)) {
                        if (kept == null) {
                            kept = new StringBuilder();
                        }
                        kept.insert(0, raw);
                    }
                    continue;
                }
                if ("trPr".equals(x.name)) {
                    for (int g = x.next(); g != XmlScanner.END && g != XmlScanner.EOF;
                            g = x.next()) {
                        if (g == XmlScanner.START) {
                            if ("tblHeader".equals(x.name)) {
                                header = onOff(x);
                                if (!header) {
                                    // stated off: kept, the writer states only a header row
                                    // and drops this once the row becomes one
                                    if (kept == null) {
                                        kept = new StringBuilder();
                                    }
                                    kept.append("<w:tblHeader w:val=\"0\"/>");
                                }
                            } else if ("ins".equals(x.name) || "del".equals(x.name)) {
                                // the row's own tracked insertion or deletion
                                rowRevision = new Revision(x.attr("id"), "del".equals(x.name)
                                        ? Revision.DELETE : Revision.INSERT, x.attr("author"),
                                        x.attr("date"));
                            } else if ("trHeight".equals(x.name)) {
                                height = x.intAttr("val", 0) / 20f;
                            } else if (!"gridBefore".equals(x.name) && !"wBefore".equals(x.name)
                                    && !"ins".equals(x.name) && !"del".equals(x.name)) {
                                // a row property the model does not hold, repeated by the writer
                                String raw = x.rawElement();
                                if (wordOnly(raw)) {
                                    if (kept == null) {
                                        kept = new StringBuilder();
                                    }
                                    kept.append(raw);
                                }
                                continue;
                            } else if ("wBefore".equals(x.name)) {
                                String raw = x.rawElement();
                                beforeWidth = wordOnly(raw) ? raw : "";
                                continue;
                            } else if ("gridBefore".equals(x.name)) {
                                int skip = Math.max(0, Math.min(MAX_COLUMNS, x.intAttr("val", 0)));
                                skipped = Math.max(skipped, skip);
                                while (row.size() < skip) {
                                    row.add(new ArrayList<Block>());
                                    rowFormats.add(Table.CellFormat.DEFAULT);
                                    span[col] = 1;
                                    col++;
                                }
                            }
                            x.skipElement();
                        }
                    }
                    continue;
                }
                if ("permStart".equals(x.name) || "permEnd".equals(x.name)
                        || isRangeMark(x.name)) {
                    blockPermission(x, row.isEmpty() ? null : row.get(row.size() - 1));
                    continue;
                }
                if ("bookmarkStart".equals(x.name)) {
                    // a bookmark between cells marks the end of the cell before it
                    rowBookmark(x, row.isEmpty() ? null : row.get(row.size() - 1));
                    continue;
                }
                if (!"tc".equals(x.name)) {
                    x.skipElement();
                    continue;
                }
                int gridSpan = 1;
                int vmerge = 0;
                int hmerge = 0;
                Table.CellFormat format = Table.CellFormat.DEFAULT;
                List<Block> cell = new ArrayList<Block>();
                for (int g = x.next(); g != XmlScanner.END; g = x.next()) {
                    if (g == XmlScanner.EOF) {
                        throw new IOException("The Word document is truncated");
                    }
                    if (g != XmlScanner.START) {
                        continue;
                    }
                    if ("tcPr".equals(x.name)) {
                        int[] sm = {gridSpan, vmerge, hmerge};
                        format = cellProperties(x, format, sm);
                        gridSpan = sm[0];
                        vmerge = sm[1];
                        hmerge = sm[2];
                    } else if ("p".equals(x.name)) {
                        paragraph(x, cell);
                    } else if ("tbl".equals(x.name)) {
                        Table inner = table(x);
                        if (inner != null) {
                            cell.add(inner);
                        }
                    } else if ("sdt".equals(x.name)) {
                        // a content control around blocks of the cell keeps its properties,
                        // as one in the body does
                        blockSdt(x, cell, false, inMainBody || keptPart != null);
                    } else if ("sdtContent".equals(x.name) || "customXml".equals(x.name)) {
                        content(x, cell, false);
                    } else if ("permStart".equals(x.name) || "permEnd".equals(x.name)
                            || isRangeMark(x.name)) {
                        blockPermission(x, cell);
                    } else if ("bookmarkStart".equals(x.name)) {
                        // between the blocks of a cell: the paragraph that follows takes it,
                        // or the cell's last one when none does
                        rowBookmark(x, null);
                    } else {
                        x.skipElement();
                    }
                }
                attachBlockBookmarks(cell);
                if (col >= MAX_COLUMNS) {
                    continue;
                }
                gridSpan = Math.min(gridSpan, MAX_COLUMNS - col);
                if (wrapHead != null) {
                    wrapCells++;
                    String head = wrapHead.toString();
                    if (wrapCells == 1 && head.length() > 0 && !wrapBad) {
                        wrapFirst = rowFormats.size();
                        wrapWas = format;
                        format = format.withDocxWrapper(head);
                    }
                }
                int anchor = col - 1;
                while (hmerge == 2 && anchor > 0 && kind[anchor] == 1) {
                    anchor--;
                }
                if (hmerge == 2 && anchor >= 0 && kind[anchor] == 0) {
                    // Word 2003's horizontal merge: the cell widens the one it continues, as a
                    // gridSpan does, and its own columns are covered
                    span[anchor] += gridSpan;
                    // what the continuation held joins the cell it widens, after that cell's
                    // own paragraphs, as Word merges it; a lone empty paragraph is only the
                    // cell's required one
                    boolean blank = cell.size() == 1 && cell.get(0) instanceof Paragraph
                            && ((Paragraph) cell.get(0)).text.length() == 0;
                    if (!cell.isEmpty() && !blank) {
                        row.get(anchor).addAll(cell);
                    }
                    for (int k = 0; k < gridSpan; k++) {
                        row.add(new ArrayList<Block>());
                        rowFormats.add(format);
                        span[col] = 1;
                        kind[col] = 1;
                        col++;
                    }
                    continue;
                }
                row.add(cell);
                rowFormats.add(format);
                span[col] = gridSpan;
                kind[col] = vmerge == 2 ? 2 : 0;
                col++;
                for (int k = 1; k < gridSpan; k++) {
                    row.add(new ArrayList<Block>());
                    rowFormats.add(format);
                    span[col] = 1;
                    kind[col] = 1;
                    col++;
                }
            }
            if (row.isEmpty()) {
                continue;
            }
            if (header && headerRun) {
                headerRows++;
            } else {
                headerRun = false;
            }
            rows.add(row);
            formats.add(rowFormats);
            heights.add(Float.valueOf(height));
            rowMarkup.add(kept == null ? "" : kept.toString());
            rowWrap.add(Table.joinRowWrap(rowSdt));
            anyRowWrap |= !rowSdt.isEmpty();
            rowRevisions.add(rowRevision);
            rowBefore.add(Integer.valueOf(skipped));
            rowBeforeWidth.add(skipped > 0 ? beforeWidth : "");
            anyBefore |= skipped > 0;
            anyRowMarkup |= kept != null;
            spans.add(span);
            kinds.add(kind);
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
        boolean[][] used = new boolean[rows.size()][columns];
        for (int r = 0; r < rows.size(); r++) {
            int[] span = spans.get(r);
            int[] kind = kinds.get(r);
            for (int c = 0; c < columns; c++) {
                if (kind[c] != 0 || used[r][c]) {
                    continue;
                }
                int w = Math.max(1, span[c]);
                int h = 1;
                while (r + h < rows.size() && kinds.get(r + h)[c] == 2 && spans.get(r + h)[c] == w) {
                    h++;
                }
                boolean free = true;
                for (int rr = r; rr < r + h && free; rr++) {
                    for (int cc = c; cc < c + w && cc < columns; cc++) {
                        if (used[rr][cc]) {
                            free = false;
                            break;
                        }
                    }
                }
                if (!free) {
                    continue;
                }
                for (int rr = r; rr < r + h; rr++) {
                    for (int cc = c; cc < c + w && cc < columns; cc++) {
                        used[rr][cc] = true;
                    }
                }
                if (w > 1 || h > 1) {
                    merges.add(new Table.Merge(r, c, h, Math.min(w, columns - c)));
                }
            }
        }
        Table t = new Table(id, rows, merges, Math.min(headerRows, rows.size()))
                .withFormatting(formats, heights).withStyle(props[0]).withLook(look)
                .withAltText(props[1], props[2]).withRtl(props[3].length() > 0)
                .withPropMarkup(props[4]).withLookMarkup(props[5]);

        if (anyRowMarkup) {
            t = t.withRowMarkup(rowMarkup);
        }
        if (anyRowWrap && rowWrap.size() == t.rows()) {
            t = t.withRowWrap(rowWrap);
        }
        if (rowRevisions.size() == t.rows()) {
            t = t.withRowRevisions(rowRevisions);
        }
        if (anyBefore) {
            t = t.withRowsBefore(rowBefore, rowBeforeWidth);
        }
        Style named = styles.get(props[0]);
        if (named != null && named.custom && "table".equals(named.type)) {
            t = t.withCustomStyle(props[0], named.tableFills[0], named.tableFills[1], named.tableFills[2]);
        }
        t = withGrid(t, grid);
        if (props[6].length() > 0) {
            // last, so it is keyed to the properties as read
            t = t.withPropChange(props[6]);
        }
        return gridChange.length() > 0 ? t.withGridChange(gridChange) : t;
    }

    /// Reads the children of a `w:tcPr` into `in`; `sm` holds the grid span and the vertical
    /// merge (1 restart, 2 continue), updated in place.
    private static Table.CellFormat cellProperties(XmlScanner x, Table.CellFormat in, int[] sm)
            throws IOException {
        Table.CellFormat format = in;
        for (int h = x.next(); h != XmlScanner.END && h != XmlScanner.EOF;
                h = x.next()) {
            if (h == XmlScanner.START) {
                if ("gridSpan".equals(x.name)) {
                    sm[0] = Math.max(1, Math.min(MAX_COLUMNS,
                            x.intAttr("val", 1)));
                } else if ("vMerge".equals(x.name)) {
                    sm[1] = "restart".equals(x.attr("val")) ? 1 : 2;
                } else if ("hMerge".equals(x.name) && sm.length > 2) {
                    sm[2] = "restart".equals(x.attr("val")) ? 1 : 2;
                } else if ("cellIns".equals(x.name) || "cellDel".equals(x.name)) {
                    // the cell's own tracked insertion or deletion
                    format = format.withRevision(new Revision(x.attr("id"),
                            "cellDel".equals(x.name) ? Revision.DELETE
                            : Revision.INSERT, x.attr("author"), x.attr("date")));
                } else if ("tcPrChange".equals(x.name)) {
                    String raw = changeMarkup(x.rawElement());
                    if (raw != null) {
                        format = format.withDocxPrChange(raw);
                    }
                    continue;
                } else if ("tcBorders".equals(x.name)) {
                    String raw = x.rawElement();
                    XmlScanner bx = new XmlScanner(new ByteArrayInputStream(raw.getBytes("UTF-8")));
                    bx.next();
                    format = cellSides(bx, format);
                    if (raw.startsWith("<w:tcBorders") && wordOnly(raw)) {
                        format = format.withDocxBorders(raw);
                    }
                    continue;
                } else if ("tcMar".equals(x.name)) {
                    format = cellSides(x, format);
                    continue;
                } else if ("shd".equals(x.name)) {
                    format = format.withShading(hex(x.attr("fill"), -1));
                    String raw = x.rawElement();
                    if (raw.startsWith("<w:shd ") && wordOnly(raw)) {
                        format = format.withDocxShd(raw);
                    }
                    continue;
                } else if ("hideMark".equals(x.name)) {
                    if (onOff(x)) {
                        format = format.withDocxHideMark();
                    }
                } else if ("noWrap".equals(x.name)) {
                    if (onOff(x)) {
                        format = format.withDocxNoWrap();
                    }
                } else if ("textDirection".equals(x.name)) {
                    format = format.withTextDirection(cellDirection(x.attr("val")));
                } else if ("vAlign".equals(x.name)) {
                    String v = x.attr("val");
                    format = format.withVerticalAlign("center".equals(v) ? Table.CellFormat.CENTER
                            : "bottom".equals(v) ? Table.CellFormat.BOTTOM : Table.CellFormat.TOP);
                }
                x.skipElement();
            }
        }
        return format;
    }

    /// The cell's format with the properties recorded in a `w:tcPrChange` in place of its own:
    /// what rejecting that change gives. Everything a `w:tcPr` sets starts from its default, so a
    /// property the cell gained in the change goes; the cell's own revision stays.
    static Table.CellFormat rejectedCellFormat(Table.CellFormat current, String change) {
        String old = innerElement(change, "<w:tcPr");
        Table.CellFormat base = current.withoutCellProperties();
        if (old == null) {
            return base;
        }
        try {
            XmlScanner x = new XmlScanner(new ByteArrayInputStream(old.getBytes("UTF-8")));
            if (x.next() == XmlScanner.START) {
                return cellProperties(x, base, new int[] {1, 0});
            }
        } catch (IOException e) {
            // markup this reader wrote itself; a failure leaves the defaults
            return base;
        }
        return base;
    }

    /// The table with the properties recorded in a `w:tblPrChange` in place of its own: the
    /// style, look, caption, description, direction and the properties kept as markup
    /// (alignment, indent, layout, cell margins, shading, floating position).
    static Table rejectedTable(Table t, String change) {
        String old = innerElement(change, "<w:tblPr");
        String[] props = {"", "", "", "", "", "", ""};
        int look = 0;
        if (old != null) {
            try {
                XmlScanner x = new XmlScanner(new ByteArrayInputStream(old.getBytes("UTF-8")));
                if (x.next() == XmlScanner.START) {
                    look = tableProperties(x, props, 0);
                }
            } catch (IOException e) {
                // markup this reader wrote itself; a failure leaves the defaults
                look = 0;
            }
        }
        return t.withStyle(props[0].length() == 0 ? null : props[0]).withLook(look)
                .withAltText(props[1], props[2]).withRtl(props[3].length() > 0)
                .withPropMarkup(props[4]).withLookMarkup(props[5]);
    }

    /// The row properties recorded in a `w:trPrChange`: index 0 the height in points (empty
    /// for none), 1 "1" when the row was a header row, 2 the properties the model keeps as
    /// markup (cantSplit, jc, cell spacing, hidden...). The grid before and after are the
    /// row's structure, not its look, and stay as they are.
    static String[] rejectedRow(String change) {
        String[] out = {"", "", ""};
        String old = innerElement(change, "<w:trPr");
        if (old == null) {
            return out;
        }
        try {
            XmlScanner x = new XmlScanner(new ByteArrayInputStream(old.getBytes("UTF-8")));
            if (x.next() != XmlScanner.START) {
                return out;
            }
            StringBuilder kept = new StringBuilder();
            for (int g = x.next(); g != XmlScanner.END && g != XmlScanner.EOF; g = x.next()) {
                if (g != XmlScanner.START) {
                    continue;
                }
                if ("trHeight".equals(x.name)) {
                    out[0] = String.valueOf(x.intAttr("val", 0) / 20f);
                } else if ("tblHeader".equals(x.name)) {
                    out[1] = onOff(x) ? "1" : "";
                } else if (!"gridBefore".equals(x.name) && !"wBefore".equals(x.name)
                        && !"gridAfter".equals(x.name) && !"wAfter".equals(x.name)
                        && !"ins".equals(x.name) && !"del".equals(x.name)) {
                    String raw = x.rawElement();
                    if (wordOnly(raw)) {
                        kept.append(raw);
                    }
                    continue;
                }
                x.skipElement();
            }
            out[2] = kept.toString();
        } catch (IOException e) {
            // markup this reader wrote itself; a failure leaves the defaults
            out[2] = "";
        }
        return out;
    }

    /// The element starting with `open` nested in a property change's markup, or null.
    private static String innerElement(String change, String open) {
        int start = change.indexOf('>');
        int at = start < 0 ? -1 : change.indexOf(open, start);
        while (at >= 0 && at + open.length() < change.length()
                && " />".indexOf(change.charAt(at + open.length())) < 0) {
            at = change.indexOf(open, at + 1);
        }
        if (at < 0) {
            return null;
        }
        String name = open.substring(1);
        int close = change.indexOf("</" + name + ">", at);
        if (close >= 0) {
            return change.substring(at, close + name.length() + 3);
        }
        int end = change.indexOf("/>", at);
        return end < 0 ? null : change.substring(at, end + 2);
    }

    /// Reads `w:tblPr`: the style id, caption and description into `props`; returns the look.
    private static int tableProperties(XmlScanner x, String[] props, int look) throws IOException {
        int out = look;
        for (int g = x.next(); g != XmlScanner.END && g != XmlScanner.EOF; g = x.next()) {
            if (g != XmlScanner.START) {
                continue;
            }
            String v = x.attr("val");
            if ("tblStyle".equals(x.name) && v != null) {
                props[0] = v;
            } else if ("tblCaption".equals(x.name) && v != null) {
                props[1] = v;
            } else if ("tblDescription".equals(x.name) && v != null) {
                props[2] = v;
            } else if ("bidiVisual".equals(x.name) && !"0".equals(v) && !"false".equals(v)) {
                props[3] = "1";
            } else if (in(x.name, UNMODELED_TABLE)) {
                String raw = x.rawElement();
                if (mainNamespaceOnly(raw)) {
                    props[4] += raw;
                }
                continue;
            } else if ("tblPrChange".equals(x.name)) {
                // the table's tracked property change, kept whole for the writer
                String raw = changeMarkup(x.rawElement());
                if (raw != null && props.length > 6) {
                    props[6] = raw;
                }
                continue;
            } else if ("tblLook".equals(x.name)) {
                if (props.length > 5) {
                    props[5] = emptyTag(x);
                }
                int hexLook = hex4(v);
                if (hexLook >= 0) {
                    out = hexLook;
                } else {
                    out = lookFlag(x, "firstRow", Table.LOOK_FIRST_ROW) | lookFlag(x, "lastRow", Table.LOOK_LAST_ROW)
                            | lookFlag(x, "firstColumn", Table.LOOK_FIRST_COLUMN)
                            | lookFlag(x, "lastColumn", Table.LOOK_LAST_COLUMN)
                            | lookFlag(x, "noHBand", Table.LOOK_NO_ROW_BANDS)
                            | lookFlag(x, "noVBand", Table.LOOK_NO_COLUMN_BANDS);
                }
            }
            x.skipElement();
        }
        return out;
    }

    /// Table properties nothing in the model stands for, kept as markup so a save writes them
    /// back: alignment, indent, layout, cell margins and spacing, floating position, and the
    /// table's own borders with their colours (the writer's single black lines otherwise).
    private static final String[] UNMODELED_TABLE = {"tblpPr", "tblOverlap", "jc", "tblBorders",
        "tblCellSpacing", "tblInd", "tblLayout", "tblCellMar", "tblStyleRowBandSize",
        "tblStyleColBandSize", "shd"};

    /// The element START was just answered for, as an empty tag in the main namespace with its
    /// attributes as read, or empty when it or an attribute is in another namespace.
    private static String emptyTag(XmlScanner x) {
        if (x.qname == null || !x.qname.startsWith("w:")) {
            return "";
        }
        StringBuilder b = new StringBuilder("<").append(x.qname);
        for (int i = 0; i < x.attrCount(); i++) {
            String n = x.attrName(i);
            if (!n.startsWith("w:")) {
                return "";
            }
            b.append(' ').append(n).append("=\"");
            String v = x.attrValue(i);
            for (int c = 0; c < v.length(); c++) {
                char ch = v.charAt(c);
                if (ch == '&') {
                    b.append("&amp;");
                } else if (ch == '<') {
                    b.append("&lt;");
                } else if (ch == '"') {
                    b.append("&quot;");
                } else {
                    b.append(ch);
                }
            }
            b.append('"');
        }
        return b.append("/>").toString();
    }

    private static int lookFlag(XmlScanner x, String name, int flag) {
        String v = x.attr(name);
        return "1".equals(v) || "true".equals(v) || "on".equals(v) ? flag : 0;
    }

    /// Reads `w:tcBorders` or `w:tcMar`, taking the top side for all four.
    private static Table.CellFormat cellSides(XmlScanner x, Table.CellFormat in) throws IOException {
        boolean borders = "tcBorders".equals(x.name);
        Table.CellFormat f = in;
        boolean seen = false;
        for (int g = x.next(); g != XmlScanner.END && g != XmlScanner.EOF; g = x.next()) {
            if (g != XmlScanner.START) {
                continue;
            }
            if (!seen) {
                seen = true;
                if (borders) {
                    String v = x.attr("val");
                    if ("nil".equals(v) || "none".equals(v)) {
                        f = f.withBorder(0, 0);
                    } else {
                        int color = hex(x.attr("color"), 0);
                        f = f.withBorder(Math.max(0.25f, x.intAttr("sz", 4) / 8f), color);
                    }
                } else {
                    f = f.withMargin(Math.max(0, x.intAttr("w", 0)) / 20f);
                }
            }
            x.skipElement();
        }
        return f;
    }

    /// The table with the widths of its grid, when the grid has one usable width per column.
    static Table withGrid(Table t, List<Float> grid) {
        if (grid.size() != t.columns()) {
            return t;
        }
        float[] w = new float[grid.size()];
        for (int i = 0; i < w.length; i++) {
            float f = grid.get(i).floatValue();
            if (f <= 0 || Float.isNaN(f) || Float.isInfinite(f)) {
                return t;
            }
            w[i] = f;
        }
        return t.withColumnWidths(w);
    }
}
