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

import com.codename1.impl.xml.XmlOut;
import com.codename1.impl.xml.XmlScanner;
import com.codename1.io.zip.ZipArchiveOutputStream;
import com.codename1.util.Base64;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;

/// The `.cn1doc` container: a ZIP whose `document.xml` holds the model.
///
/// The XML vocabulary is the Codename One word processor's, so a file from either side opens in
/// the other. Elements and attributes this model has no place for (sections, comments,
/// revisions, notes, fields) are skipped on reading; an `original.docx` entry is ignored.
final class NativeFormat {
    private static final String ENTRY = "document.xml";

    private NativeFormat() {
    }

    static void write(Document d, OutputStream out) throws IOException {
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out);
        zip.putNextEntry(new ZipEntry(ENTRY));
        XmlOut x = new XmlOut(zip);
        x.raw("<?xml version=\"1.0\" encoding=\"UTF-8\"?><document version=\"1\"");
        x.attr("title", d.title).attr("next", String.valueOf(d.nextId));
        x.raw(" trackChanges=\"").raw(String.valueOf(d.trackChanges)).raw("\"");
        if (!Document.NO_PROTECTION.equals(d.protection)) {
            x.attr("protection", d.protection);
        }
        if (!d.theme.isDefault()) {
            x.attr("theme", d.theme.encode());
        }
        if (d.watermark.length() > 0) {
            x.attr("watermark", d.watermark);
        }
        x.raw(">");
        page(x, d.page);
        headerSet(x, d.headerFooters());
        blocks(x, d.blocks);
        comments(x, d.comments);
        for (Source src : d.sources) {
            x.raw("<source").attr("tag", src.tag).attr("type", src.type).attr("author", src.author)
                    .attr("title", src.title).attr("year", src.year).attr("publisher", src.publisher)
                    .attr("url", src.url).attr("markup", src.markup).raw("/>");
        }
        for (StyleDef st : d.styles) {
            x.raw("<styleDef").attr("name", st.name);
            if (st.font != null) {
                x.attr("font", st.font);
            }
            x.attr("size", String.valueOf(st.size)).attr("color", String.valueOf(st.color))
                    .attr("bold", String.valueOf(st.bold)).attr("italic", String.valueOf(st.italic))
                    .attr("underline", String.valueOf(st.underline));
            if (st.character) {
                x.attr("character", "true");
            }
            x.raw("/>");
        }
        x.raw("</document>");
        x.flush();
        zip.closeEntry();
        zip.finish();
    }

    private static void page(XmlOut x, PageSpec p) throws IOException {
        x.raw("<page");
        x.attr("width", Ids.fmt(p.width)).attr("height", Ids.fmt(p.height));
        x.attr("top", Ids.fmt(p.top)).attr("right", Ids.fmt(p.right));
        x.attr("bottom", Ids.fmt(p.bottom)).attr("left", Ids.fmt(p.left));
        x.attr("columns", p.columns).attr("columnGap", Ids.fmt(p.columnGap));
        if (p.pageColor >= 0) {
            x.attr("color", p.pageColor);
        }
        if (p.borderWidth > 0) {
            x.attr("border", Ids.fmt(p.borderWidth)).attr("borderColor", p.borderColor);
        }
        if (p.headerDistance >= 0) {
            x.attr("headerDistance", Ids.fmt(p.headerDistance));
        }
        if (p.footerDistance >= 0) {
            x.attr("footerDistance", Ids.fmt(p.footerDistance));
        }
        if (p.lineNumbers > 0) {
            x.attr("lineNumbers", p.lineNumbers);
        }
        if (p.linesPerPage > 0) {
            x.attr("gridLines", p.linesPerPage);
        }
        if (p.charsPerLine > 0) {
            x.attr("gridChars", p.charsPerLine);
        }
        if (p.textFlags != 0) {
            x.attr("textFlags", p.textFlags);
        }
        if (p.verticalAlign != PageSpec.VALIGN_TOP) {
            x.attr("verticalAlign", p.verticalAlign);
        }
        if (p.numberFormat != PageSpec.NUMBER_DECIMAL || p.numberStart != 1) {
            x.attr("numberFormat", p.numberFormat).attr("numberStart", p.numberStart);
        }
        x.raw("/>");
    }

    private static void headerSet(XmlOut x, HeaderFooters h) throws IOException {
        furniture(x, "header", "default", h.header);
        furniture(x, "header", "first", h.firstHeader);
        furniture(x, "header", "even", h.evenHeader);
        furniture(x, "footer", "default", h.footer);
        furniture(x, "footer", "first", h.firstFooter);
        furniture(x, "footer", "even", h.evenFooter);
    }

    /// Reads one header or footer element into its slot: header default, first, even, then
    /// footer default, first, even.
    private static void readFurniture(XmlScanner x, List<Block>[] slots, Set<String> ids)
            throws IOException {
        boolean head = "header".equals(x.name);
        String kind = x.attr("kind");
        int k = "first".equals(kind) ? 1 : "even".equals(kind) ? 2 : 0;
        List<Block> b = new ArrayList<Block>();
        for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
            if (e == XmlScanner.EOF) {
                throw new IOException("Truncated .cn1doc document");
            }
            if (e == XmlScanner.START && !block(x, b, ids)) {
                x.skipElement();
            }
        }
        slots[(head ? 0 : 3) + k] = b;
    }

    private static HeaderFooters slotsToSet(List<Block>[] f) {
        return new HeaderFooters(f[0], f[3], f[1], f[4], f[2], f[5]);
    }

    private static void furniture(XmlOut x, String element, String kind, List<Block> blocks)
            throws IOException {
        if (blocks == null || blocks.isEmpty() && "default".equals(kind)) {
            return;
        }
        x.raw("<").raw(element).attr("kind", kind).raw(">");
        blocks(x, blocks);
        x.raw("</").raw(element).raw(">");
    }

    static void blocks(XmlOut x, List<Block> blocks) throws IOException {
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                paragraph(x, (Paragraph) b);
            } else if (b instanceof Table) {
                table(x, (Table) b);
            } else if (b instanceof Picture) {
                picture(x, (Picture) b);
            } else if (b instanceof SectionBreak) {
                SectionBreak br = (SectionBreak) b;
                x.raw("<section").attr("id", br.id)
                        .attr("newPage", String.valueOf(br.newPage));
                if (br.headers != null) {
                    x.attr("ownHeaders", "true");
                }
                x.raw(">");
                page(x, br.page);
                if (br.headers != null) {
                    headerSet(x, br.headers);
                }
                x.raw("</section>");
            }
        }
    }

    private static void paragraph(XmlOut x, Paragraph p) throws IOException {
        // an attribute is written only when it differs from what readParagraph assumes for a
        // missing one: a plain paragraph took 300 bytes of defaults, and a 45 MB text file
        // unpacked to 250 MB
        x.raw("<p").attr("id", p.id);
        if (!"Normal".equals(p.style)) {
            x.attr("style", p.style);
        }
        if (!Paragraph.LEFT.equals(p.align)) {
            x.attr("align", p.align);
        }
        if (!Paragraph.NO_LIST.equals(p.list)) {
            x.attr("list", p.list);
        }
        if (p.listLevel != 0) {
            x.attr("listLevel", p.listLevel);
        }
        if (p.listStart != 0) {
            x.attr("listStart", p.listStart);
        }
        number(x, "before", p.before, 0);
        number(x, "after", p.after, 8);
        number(x, "indent", p.indent, 0);
        number(x, "spacing", p.lineSpacing, (float) 1.15);
        if (p.pageBreak) {
            x.attr("pageBreak", "true");
        }
        if (p.keepNext) {
            x.attr("keepNext", "true");
        }
        number(x, "firstLine", p.firstLine, 0);
        number(x, "rightIndent", p.rightIndent, 0);
        // the later attributes are written only when set, so older files read the same
        if (p.keepLines) {
            x.attr("keepLines", "true");
        }
        if (p.columnBreak) {
            x.attr("columnBreak", "true");
        }
        if (!p.bookmarks.isEmpty()) {
            StringBuilder bm = new StringBuilder();
            for (String n : p.bookmarks) {
                if (bm.length() > 0) {
                    bm.append(' ');
                }
                bm.append(n);
            }
            x.attr("bookmarks", bm.toString());
        }
        if (p.dropCapLines > 0) {
            x.attr("dropCap", p.dropCapLines);
            if (p.dropCapMargin) {
                x.attr("dropCapMargin", "true");
            }
        }
        if (!p.widowControl) {
            x.attr("widowControl", "false");
        }
        if (p.outlineLevel > 0) {
            x.attr("outlineLevel", p.outlineLevel);
        }
        if (p.rtl) {
            x.attr("rtl", "true");
        } else if (p.ltr) {
            x.attr("rtl", "false");
        }
        if (p.shading >= 0) {
            x.attr("shading", p.shading);
        }
        if (p.borders != 0) {
            x.attr("borders", p.borders).attr("borderColor", p.borderColor)
                    .attr("borderWidth", Ids.fmt(p.borderWidth));
        }
        if (p.listFormat.length() > 0) {
            x.attr("listFormat", p.listFormat);
        }
        // markup a source file gave, kept while the model says it still describes the paragraph
        x.attr("formatChange", nonEmpty(p.formatChange())).attr("odfMarkText", p.odfMarkText);
        x.raw(">");
        Paragraph previous = p.formatBefore();
        if (previous != null) {
            // the format rejecting the tracked change restores; its text is this paragraph's
            x.raw("<previousFormat>");
            paragraph(x, previous.withText(new RichText.Builder().build()));
            x.raw("</previousFormat>");
        }
        for (TabStop tab : p.tabs) {
            x.raw("<tab").attr("pos", Ids.fmt(tab.position)).attr("align", tab.alignment)
                    .attr("leader", tab.leader == 0 ? "" : String.valueOf(tab.leader)).raw("/>");
        }
        RichText t = p.text;
        for (int i = 0; i < t.runCount(); i++) {
            TextStyle s = t.runStyle(i);
            Inline o = t.runObject(i);
            if (o instanceof Equation) {
                Equation e = (Equation) o;
                x.raw("<equation").attr("linear", e.linear).attr("display", String.valueOf(e.display))
                        .attr("professional", String.valueOf(e.professional)).raw(">");
                run(x, s, "");
                x.raw("</equation>");
            } else if (o instanceof ContentControl) {
                ContentControl c = (ContentControl) o;
                x.raw("<control").attr("type", c.typeName()).attr("tag", c.tag).attr("title", c.title)
                        .attr("text", c.text).attr("placeholder", c.placeholder)
                        .attr("items", ContentControl.joinItems(c.items()))
                        .attr("dateFormat", c.dateFormat).attr("gallery", c.gallery)
                        .attr("checked", String.valueOf(c.checked))
                        .attr("lockContent", String.valueOf(c.lockContent))
                        .attr("lockControl", String.valueOf(c.lockControl)).raw(">");
                run(x, s, "");
                x.raw("</control>");
            } else if (o instanceof Field) {
                Field f = (Field) o;
                x.raw("<field").attr("instruction", f.instruction).attr("result", f.result)
                        .attr("locked", String.valueOf(f.locked))
                        .attr("odfElement", f.odfElement).attr("odfAttributes", f.odfAttributes)
                        .attr("formData", f.docxFormData).attr("simple", f.docxSimple ? "true" : null)
                        .raw(" showCode=\"false\">");
                run(x, s, "");
                RichText styled = f.styledResult();
                if (styled != null) {
                    // a result in several formats, run by run, while its text is the result
                    x.raw("<result>");
                    for (int k = 0; k < styled.runCount(); k++) {
                        run(x, styled.runStyle(k), styled.runText(k));
                    }
                    x.raw("</result>");
                }
                x.raw("</field>");
            } else if (o instanceof Note) {
                Note n = (Note) o;
                x.raw("<note").attr("id", n.id).attr("kind", n.kind).attr("mark", n.mark)
                        .attr("label", "").raw(">");
                run(x, s, "");
                blocks(x, n.blocks);
                x.raw("</note>");
            } else if (o instanceof TextBreak) {
                x.raw("<break").attr("kind", ((TextBreak) o).kind).raw(">");
                run(x, s, "");
                x.raw("</break>");
            } else if (o instanceof Picture) {
                // the empty run carries the style the object's character has
                run(x, s, "");
                picture(x, (Picture) o);
            } else if (o instanceof EmbeddedComponent) {
                EmbeddedComponent e = (EmbeddedComponent) o;
                run(x, s, "");
                x.raw("<component").attr("type", e.type).attr("width", Ids.fmt(e.width))
                        .attr("height", Ids.fmt(e.height)).raw("><state>");
                x.text(e.state, false);
                x.raw("</state>");
                byte[] snap = e.snapshot();
                if (snap != null) {
                    x.raw("<snapshot>").raw(Base64.encodeNoNewline(snap)).raw("</snapshot>");
                }
                x.raw("</component>");
            } else {
                run(x, s, t.runText(i));
            }
        }
        x.raw("</p>");
    }

    private static void number(XmlOut x, String name, float value, float missing) throws IOException {
        if (value != missing) {
            x.attr(name, Ids.fmt(value));
        }
    }

    private static void flag(XmlOut x, String name, boolean value) throws IOException {
        if (value) {
            x.attr(name, "true");
        }
    }

    private static void run(XmlOut x, TextStyle s, String text) throws IOException {
        // as for paragraphs, only what differs from readStyle's defaults is written
        x.raw("<r");
        if (!"Serif".equals(s.font)) {
            x.attr("font", s.font);
        }
        number(x, "size", s.size, 12);
        if (s.color != 0x202833) {
            x.attr("color", Integer.toHexString(s.color));
        }
        if (s.background != TextStyle.NO_BACKGROUND && s.background != 0xffffff) {
            x.attr("background", Integer.toHexString(s.background));
        }
        flag(x, "bold", s.bold);
        flag(x, "italic", s.italic);
        flag(x, "underline", s.underline);
        flag(x, "strike", s.strike);
        if (s.link.length() > 0) {
            x.attr("link", s.link);
        }
        if (!TextStyle.BASELINE.equals(s.script)) {
            x.attr("script", s.script);
        }
        // effects are written only when set, so a plain run stays as short as it was
        if (s.effects != 0) {
            x.attr("effects", s.effects);
        }
        if (s.spacing != 0) {
            x.attr("spacing", Ids.fmt(s.spacing));
        }
        if (s.position != 0) {
            x.attr("position", Ids.fmt(s.position));
        }
        if (s.scale != 100) {
            x.attr("scale", s.scale);
        }
        if (s.ruby.length() > 0) {
            x.attr("ruby", s.ruby);
        }
        if (s.charStyle.length() > 0) {
            x.attr("charStyle", s.charStyle);
        }
        if (s.enclose != TextStyle.ENCLOSE_NONE) {
            x.attr("enclose", s.enclose);
        }
        x.attr("highlight", nonEmpty(s.highlight)).attr("wrap", nonEmpty(s.wrap))
                .attr("markup", nonEmpty(s.markup)).attr("lang", nonEmpty(s.getLanguage()))
                .attr("linkField", nonEmpty(s.linkField))
                .attr("formatChange", nonEmpty(s.formatChange));
        Revision r = s.revision;
        if (r != null) {
            x.attr("revision-id", r.id.length() == 0 ? "r0" : r.id).attr("revision-kind", r.kind)
                    .attr("revision-author", r.author).attr("revision-date", r.date);
            if (r.name.length() > 0) {
                x.attr("revision-name", r.name);
            }
        }
        x.raw(">");
        TextStyle previous = s.formatChange.length() > 0 ? s.formatBefore() : null;
        if (previous != null) {
            // the style rejecting the tracked change restores, ahead of the text
            x.raw("<previousFormat>");
            run(x, previous, "");
            x.raw("</previousFormat>");
        }
        x.text(text, false);
        x.raw("</r>");
    }

    private static void comments(XmlOut x, List<Comment> comments) throws IOException {
        for (Comment c : comments) {
            x.raw("<comment").attr("id", c.id).attr("author", c.author).attr("startId", c.startId)
                    .attr("start", c.start).attr("endId", c.endId).attr("end", c.end)
                    .attr("resolved", String.valueOf(c.resolved));
            if (c.parentId != null) {
                x.attr("parent", c.parentId);
            }
            if (c.date.length() > 0) {
                x.attr("date", c.date);
            }
            x.attr("durableId", c.durableId).attr("dateUtc", c.dateUtc);
            x.raw("><text>");
            x.text(c.text, false);
            x.raw("</text></comment>");
        }
    }

    private static void table(XmlOut x, Table t) throws IOException {
        x.raw("<table").attr("id", t.id);
        if (t.headerRows > 0) {
            x.attr("headerRows", t.headerRows);
        }
        if (t.look() != Table.LOOK_DEFAULT) {
            x.attr("look", t.look());
        }
        x.attr("style", nonEmpty(t.style())).attr("caption", nonEmpty(t.caption()))
                .attr("description", nonEmpty(t.description())).attr("styleColors", t.customStyleSpec())
                .attr("rtl", t.rtl() ? "true" : null);
        x.raw(">");
        for (Float w : t.columnWidths()) {
            x.raw("<col").attr("width", Ids.fmt(w.floatValue())).raw("/>");
        }
        for (int r = 0; r < t.rows(); r++) {
            x.raw("<row");
            if (t.rowHeight(r) > 0) {
                x.attr("height", Ids.fmt(t.rowHeight(r)));
            }
            if (t.gridBefore(r) > 0) {
                x.attr("gridBefore", t.gridBefore(r)).attr("gridBeforeWidth", t.gridBeforeMarkup(r));
            }
            x.raw(">");
            for (int c = 0; c < t.columns(); c++) {
                Table.CellFormat f = t.cellFormat(r, c);
                x.raw("<cell");
                if (f.shading >= 0) {
                    x.attr("shade", Ids.hex(f.shading));
                }
                if (f.borderWidth >= 0) {
                    x.attr("border", Ids.fmt(f.borderWidth)).attr("borderColor", Ids.hex(f.borderColor));
                }
                if (f.verticalAlign != Table.CellFormat.TOP) {
                    x.attr("valign", f.verticalAlign);
                }
                if (f.isVertical()) {
                    x.attr("textDirection", f.textDirection);
                }
                if (f.margin >= 0) {
                    x.attr("margin", Ids.fmt(f.margin));
                }
                x.attr("writingMode", f.getWritingMode()).attr("hideMark", f.docxHideMark ? "true" : null)
                        .attr("noWrap", f.docxNoWrap ? "true" : null);
                x.raw(">");
                blocks(x, t.cell(r, c));
                x.raw("</cell>");
            }
            x.raw("</row>");
        }
        for (int i = 0; i < t.merges.size(); i++) {
            Table.Merge m = t.merges.get(i);
            x.raw("<merge").attr("row", m.row).attr("column", m.column).attr("rows", m.rows)
                    .attr("columns", m.columns).raw("/>");
        }
        x.raw("</table>");
    }

    private static String nonEmpty(String s) {
        return s.length() == 0 ? null : s;
    }

    private static void picture(XmlOut x, Picture p) throws IOException {
        x.raw("<picture").attr("id", p.id).attr("width", Ids.fmt(p.width))
                .attr("height", Ids.fmt(p.height)).attr("align", p.align)
                .attr("wrap", p.wrap).attr("offsetY", Ids.fmt(p.offsetY))
                .attr("distance", Ids.fmt(p.distance))
                .attr("alt", p.description).attr("type", p.mimeType);
        if (p.hasOffsetX()) {
            x.attr("offsetX", Ids.fmt(p.offsetX));
        }
        if (!p.format.isNone()) {
            x.attr("format", PictureFormatXml.nativeValue(p.format));
        }
        if (p.shape != null) {
            x.attr("shape", p.shape.nativeValue());
            if (p.shape.extraValue() != null) {
                x.attr("shapeExtra", p.shape.extraValue());
            }
            x.raw("/>");
            return;
        }
        if (p.isLinked()) {
            x.attr("source", p.source).raw("/>");
            return;
        }
        x.raw(">");
        if (p.isStreamed()) {
            streamBase64(x, p);
        } else {
            x.raw(Base64.encodeNoNewline(p.data()));
        }
        x.raw("</picture>");
    }

    // a clip left in its package, encoded a chunk at a time; every chunk but the last is a
    // whole number of three-byte groups, so the pieces join into one Base64 text
    private static void streamBase64(XmlOut x, Picture p) throws IOException {
        InputStream in = p.openStream();
        try {
            byte[] chunk = new byte[3 * 16384];
            int n = chunk.length;
            while (n == chunk.length) {
                n = 0;
                while (n < chunk.length) {
                    int r = in.read(chunk, n, chunk.length - n);
                    if (r < 0) {
                        break;
                    }
                    n += r;
                }
                if (n == chunk.length) {
                    x.raw(Base64.encodeNoNewline(chunk));
                } else if (n > 0) {
                    byte[] last = new byte[n];
                    System.arraycopy(chunk, 0, last, 0, n);
                    x.raw(Base64.encodeNoNewline(last));
                }
            }
        } finally {
            in.close();
        }
    }

    static Document read(InputStream in) throws IOException {
        com.codename1.impl.office.ZipParts.Guard zip = new com.codename1.impl.office.ZipParts.Guard(
                in, ".cn1doc file");
        for (ZipEntry e = zip.next(); e != null; e = zip.next()) {
            if (ENTRY.equals(e.getName())) {
                return parse(new XmlScanner(zip));
            }
        }
        throw new IOException("Not a .cn1doc file: no " + ENTRY);
    }

    private static Document parse(XmlScanner x) throws IOException {
        if (x.next() != XmlScanner.START || !"document".equals(x.name)) {
            throw new IOException("Not a .cn1doc document");
        }
        if (!"1".equals(x.attr("version"))) {
            throw new IOException("Unsupported .cn1doc version " + x.attr("version"));
        }
        String title = x.attr("title");
        boolean track = x.boolAttr("trackChanges");
        String protection = x.attr("protection");
        List<Source> sources = new ArrayList<Source>();
        List<StyleDef> defs = new ArrayList<StyleDef>();
        List<Comment> comments = new ArrayList<Comment>();
        long next = (long) x.doubleAttr("next", 1);
        PageSpec page = null;
        @SuppressWarnings("unchecked")
        List<Block>[] furniture = new List[6];
        String watermark = x.attr("watermark");
        DocTheme theme = DocTheme.decode(x.attr("theme"));
        Set<String> ids = new HashSet<String>();
        List<Block> blocks = new ArrayList<Block>();
        for (int ev = x.next(); ev != XmlScanner.END; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated .cn1doc document");
            }
            if (ev != XmlScanner.START) {
                continue;
            }
            if ("page".equals(x.name)) {
                page = readPage(x);
            } else if ("header".equals(x.name) || "footer".equals(x.name)) {
                readFurniture(x, furniture, ids);
            } else if ("source".equals(x.name)) {
                String tag = x.attr("tag");
                if (tag != null && tag.length() > 0) {
                    sources.add(new Source(tag, x.attr("type"), x.attr("author"), x.attr("title"),
                            x.attr("year"), x.attr("publisher"), x.attr("url"))
                            .withMarkup(x.attr("markup")));
                }
                x.skipElement();
            } else if ("styleDef".equals(x.name)) {
                String name = x.attr("name");
                if (name != null && name.length() > 0) {
                    defs.add(new StyleDef(name, x.attr("font"), (float) x.doubleAttr("size", 0),
                            (int) x.doubleAttr("color", -1), x.boolAttr("bold"),
                            x.boolAttr("italic"), x.boolAttr("underline"))
                            .withCharacter(x.boolAttr("character")));
                }
                x.skipElement();
            } else if ("comment".equals(x.name)) {
                Comment c = readComment(x);
                if (c != null) {
                    comments.add(c);
                }
            } else if (!block(x, blocks, ids)) {
                x.skipElement();
            }
        }
        Document d = new Document(blocks, page, title, next, comments, track);
        if (!sources.isEmpty()) {
            d = d.withSources(sources);
        }
        if (!defs.isEmpty()) {
            d = d.withStyles(defs);
        }
        if (protection != null && protection.length() > 0) {
            d = d.withProtection(protection);
        }
        d = d.withHeaderFooters(slotsToSet(furniture));
        if (theme != null) {
            d = d.withThemeKept(theme);
        }
        if (watermark != null && watermark.length() > 0) {
            d = d.withWatermark(watermark);
        }
        return d;
    }

    private static PageSpec readPage(XmlScanner x) throws IOException {
        PageSpec page;
        try {
            page = new PageSpec((float) x.doubleAttr("width", 595.28),
                    (float) x.doubleAttr("height", 841.89), (float) x.doubleAttr("top", 54),
                    (float) x.doubleAttr("right", 54), (float) x.doubleAttr("bottom", 54),
                    (float) x.doubleAttr("left", 54)).withColumns(x.intAttr("columns", 1),
                    (float) x.doubleAttr("columnGap", 36))
                    .withPageColor(x.intAttr("color", -1))
                    .withBorder((float) x.doubleAttr("border", 0), x.intAttr("borderColor", 0))
                    .withNumbering(x.intAttr("numberFormat", 0), x.intAttr("numberStart", 1))
                    .withHeaderDistance((float) x.doubleAttr("headerDistance", -1),
                            (float) x.doubleAttr("footerDistance", -1))
                    .withLineNumbers(x.intAttr("lineNumbers", 0))
                    .withVerticalAlign(x.intAttr("verticalAlign", 0))
                    .withGrid(x.intAttr("gridLines", 0), x.intAttr("gridChars", 0))
                    .withTextFlags(x.intAttr("textFlags", 0));
        } catch (IllegalArgumentException e) {
            throw damaged("page", e);
        }
        x.skipElement();
        return page;
    }

    /// Reads the block whose start tag the scanner is on into `out`, or answers false when the
    /// element is not a block.
    static boolean block(XmlScanner x, List<Block> out, Set<String> ids)
            throws IOException {
        if ("p".equals(x.name)) {
            out.add(readParagraph(x, ids));
            return true;
        }
        if ("table".equals(x.name)) {
            out.add(readTable(x, ids));
            return true;
        }
        if ("picture".equals(x.name)) {
            Picture p = readPicture(x, ids);
            if (p != null) {
                out.add(p);
            }
            return true;
        }
        if ("section".equals(x.name)) {
            String id = id(x, ids);
            boolean newPage = !"false".equals(x.attr("newPage"));
            boolean own = "true".equals(x.attr("ownHeaders"));
            @SuppressWarnings("unchecked")
            List<Block>[] slots = new List[6];
            PageSpec page = null;
            for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
                if (e == XmlScanner.EOF) {
                    throw new IOException("Truncated section " + id);
                }
                if (e == XmlScanner.START) {
                    if ("page".equals(x.name)) {
                        page = readPage(x);
                    } else if ("header".equals(x.name) || "footer".equals(x.name)) {
                        readFurniture(x, slots, ids);
                    } else {
                        x.skipElement();
                    }
                }
            }
            out.add(new SectionBreak(id, page, newPage, own ? slotsToSet(slots) : null));
            return true;
        }
        return false;
    }

    private static String id(XmlScanner x, Set<String> ids) throws IOException {
        String id = x.attr("id");
        if (id == null || id.length() == 0) {
            throw new IOException("A block without an id");
        }
        if (!ids.add(id)) {
            throw new IOException("Duplicate block id " + id);
        }
        return id;
    }

    private static Paragraph readParagraph(XmlScanner x, Set<String> ids) throws IOException {
        String id = id(x, ids);
        String style = x.attr("style");
        String align = x.attr("align");
        String list = x.attr("list");
        int level = x.intAttr("listLevel", 0);
        int start = x.intAttr("listStart", 0);
        float before = (float) x.doubleAttr("before", 0);
        float after = (float) x.doubleAttr("after", 8);
        float indent = (float) x.doubleAttr("indent", 0);
        float spacing = (float) x.doubleAttr("spacing", 1.15);
        boolean pageBreak = x.boolAttr("pageBreak");
        boolean columnBreak = x.boolAttr("columnBreak");
        List<String> bookmarks = Bookmarks.splitNames(x.attr("bookmarks"));
        int dropCap = x.intAttr("dropCap", 0);
        boolean dropCapMargin = x.boolAttr("dropCapMargin");
        boolean keepNext = x.boolAttr("keepNext");
        float firstLine = (float) x.doubleAttr("firstLine", 0);
        float rightIndent = (float) x.doubleAttr("rightIndent", 0);
        boolean keepLines = x.boolAttr("keepLines");
        boolean widow = !"false".equals(x.attr("widowControl"));
        int outline = x.intAttr("outlineLevel", 0);
        String rtlAttr = x.attr("rtl");
        int direction = rtlAttr == null ? Paragraph.DIRECTION_INHERIT
                : "true".equals(rtlAttr) ? Paragraph.DIRECTION_RTL : Paragraph.DIRECTION_LTR;
        int shading = x.intAttr("shading", -1);
        int borders = x.intAttr("borders", 0);
        int borderColor = x.intAttr("borderColor", 0);
        float borderWidth = (float) x.doubleAttr("borderWidth", 0.5);
        String listFormat = x.attr("listFormat");
        String formatChange = x.attr("formatChange");
        String odfMarkText = x.attr("odfMarkText");
        List<TabStop> tabs = new ArrayList<TabStop>();
        RichText.Builder text = new RichText.Builder();
        int depth = 0;
        TextStyle style0 = null;
        Paragraph previous = null;
        for (int ev = x.next(); ; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated paragraph " + id);
            }
            if (ev == XmlScanner.START) {
                if ("previousFormat".equals(x.name) && depth > 0) {
                    // inside a run: the style before the run's tracked change
                    TextStyle runBefore = readPreviousStyle(x);
                    if (style0 != null && runBefore != null) {
                        style0 = style0.withFormatChange(style0.formatChange, runBefore);
                    }
                } else if ("previousFormat".equals(x.name)) {
                    previous = readPreviousParagraph(x);
                } else if ("tab".equals(x.name)) {
                    String l = x.attr("leader");
                    tabs.add(new TabStop((float) x.doubleAttr("pos", 0), x.attr("align"),
                            l == null || l.length() == 0 ? 0 : l.charAt(0)));
                    x.skipElement();
                } else if ("r".equals(x.name)) {
                    style0 = readStyle(x);
                    depth++;
                } else if ("equation".equals(x.name)) {
                    Equation e = new Equation(x.attr("linear"), x.boolAttr("display"),
                            !"false".equals(x.attr("professional")));
                    text.append(e, objectStyle(x));
                } else if ("control".equals(x.name)) {
                    ContentControl c = new ContentControl(ContentControl.typeOf(x.attr("type")),
                            x.attr("tag"), x.attr("title"), x.attr("text"), x.attr("placeholder"),
                            ContentControl.splitItems(x.attr("items")), x.attr("dateFormat"),
                            x.attr("gallery"), x.boolAttr("checked"), x.boolAttr("lockContent"),
                            x.boolAttr("lockControl"), false);
                    text.append(c, objectStyle(x));
                } else if ("field".equals(x.name)) {
                    Field f = new Field(x.attr("instruction"), x.attr("result"),
                            x.boolAttr("locked"));
                    String odfElement = x.attr("odfElement");
                    f = odfElement != null ? f.withOdfElement(odfElement, x.attr("odfAttributes"))
                            : f.withOdfAttributes(x.attr("odfAttributes"));
                    f = f.withDocxFormData(x.attr("formData")).withDocxSimple(x.boolAttr("simple"));
                    RichText.Builder runs = new RichText.Builder();
                    TextStyle fs = objectStyle(x, runs);
                    RichText built = runs.build();
                    text.append(built.runCount() > 1 ? f.withResultRuns(built) : f, fs);
                } else if ("break".equals(x.name)) {
                    TextBreak br = TextBreak.of(x.attr("kind"));
                    text.append(br, objectStyle(x));
                } else if ("note".equals(x.name)) {
                    TextStyle[] noteStyle = {style0};
                    Note note = readNote(x, noteStyle);
                    text.append(note, noteStyle[0]);
                } else if ("picture".equals(x.name)) {
                    Picture pic = readPicture(x, ids);
                    if (pic != null) {
                        text.append(pic, style0);
                    }
                } else if ("component".equals(x.name)) {
                    Inline o = readComponent(x);
                    if (o != null) {
                        text.append(o, style0);
                    }
                } else {
                    x.skipElement();
                }
            } else if (ev == XmlScanner.TEXT) {
                if (depth > 0) {
                    text.append(x.text, style0);
                }
            } else {
                if (depth == 0) {
                    break;
                }
                depth--;
            }
        }
        return new Paragraph(id, style, align, list, level, start, before, after, indent, spacing,
                pageBreak, keepNext, text.build()).withIndents(indent, firstLine, rightIndent)
                .withTabs(tabs).withKeepLines(keepLines).withWidowControl(widow).withOutlineLevel(outline)
                .withDirection(direction).withShading(shading).withBorders(borders, borderColor, borderWidth)
                .withListFormat(listFormat).withColumnBreak(columnBreak)
                .withBookmarks(bookmarks).withDropCap(dropCap, dropCapMargin)
                .withOdfMarkText(odfMarkText).withFormatChange(formatChange, previous);
    }

    /// The paragraph inside a `previousFormat` element, read to the element's end; null when
    /// it holds none.
    private static Paragraph readPreviousParagraph(XmlScanner x) throws IOException {
        Paragraph p = null;
        for (int ev = x.next(); ; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated previous format");
            }
            if (ev == XmlScanner.START) {
                if ("p".equals(x.name) && p == null) {
                    // its id repeats the paragraph's own, so it is checked against no others
                    p = readParagraph(x, new HashSet<String>());
                } else {
                    x.skipElement();
                }
            } else if (ev == XmlScanner.END) {
                return p;
            }
        }
    }

    /// The run style inside a `previousFormat` element, read to the element's end; null when
    /// it holds none.
    private static TextStyle readPreviousStyle(XmlScanner x) throws IOException {
        TextStyle s = null;
        for (int ev = x.next(); ; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated previous format");
            }
            if (ev == XmlScanner.START) {
                if ("r".equals(x.name) && s == null) {
                    s = readStyle(x);
                }
                x.skipElement();
            } else if (ev == XmlScanner.END) {
                return s;
            }
        }
    }

    /// Reads to the end of a field and answers the style of the run inside it.
    private static TextStyle objectStyle(XmlScanner x) throws IOException {
        return objectStyle(x, null);
    }

    /// The style of an object element, and when `result` is given, the runs of its `result`
    /// child appended to it.
    private static TextStyle objectStyle(XmlScanner x, RichText.Builder result) throws IOException {
        TextStyle style = null;
        for (int ev = x.next(); ev != XmlScanner.END; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated field");
            }
            if (ev == XmlScanner.START) {
                if ("r".equals(x.name) && style == null) {
                    style = readStyle(x);
                } else if (result != null && "result".equals(x.name)) {
                    resultRuns(x, result);
                    continue;
                }
                x.skipElement();
            }
        }
        return style;
    }

    /// Appends the runs of a field's `result` element to `out`, consuming the element.
    private static void resultRuns(XmlScanner x, RichText.Builder out) throws IOException {
        for (int ev = x.next(); ev != XmlScanner.END; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated field result");
            }
            if (ev == XmlScanner.START) {
                if (!"r".equals(x.name)) {
                    x.skipElement();
                    continue;
                }
                TextStyle s = readStyle(x);
                StringBuilder t = new StringBuilder();
                for (int e = x.next(); e != XmlScanner.END; e = x.next()) {
                    if (e == XmlScanner.EOF) {
                        throw new IOException("Truncated field result");
                    }
                    if (e == XmlScanner.TEXT) {
                        t.append(x.text);
                    } else if (e == XmlScanner.START) {
                        x.skipElement();
                    }
                }
                out.append(t.toString(), s);
            }
        }
    }

    private static EmbeddedComponent readComponent(XmlScanner x) throws IOException {
        String type = x.attr("type");
        float w = (float) x.doubleAttr("width", 0);
        float h = (float) x.doubleAttr("height", 0);
        String state = "";
        byte[] snap = null;
        for (int ev = x.next(); ev != XmlScanner.END; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated component");
            }
            if (ev == XmlScanner.START) {
                if ("state".equals(x.name)) {
                    state = x.elementText();
                } else if ("snapshot".equals(x.name)) {
                    snap = Base64.decode(Ids.ascii(x.elementText().trim()));
                } else {
                    x.skipElement();
                }
            }
        }
        if (type == null || type.length() == 0 || Float.isNaN(w) || Float.isNaN(h) || w <= 0
                || h <= 0) {
            return null;
        }
        return new EmbeddedComponent(type, state, w, h, snap);
    }

    private static Note readNote(XmlScanner x, TextStyle[] style) throws IOException {
        String id = x.attr("id");
        String kind = x.attr("kind");
        String mark = x.attr("mark");
        List<Block> content = new ArrayList<Block>();
        Set<String> storyIds = new HashSet<String>();
        for (int ev = x.next(); ev != XmlScanner.END; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated note");
            }
            if (ev == XmlScanner.START) {
                if ("r".equals(x.name)) {
                    style[0] = readStyle(x);
                    x.skipElement();
                } else if (!block(x, content, storyIds)) {
                    x.skipElement();
                }
            }
        }
        return new Note(id == null || id.length() == 0 ? "n0" : id, kind, mark, content);
    }

    private static Comment readComment(XmlScanner x) throws IOException {
        String id = x.attr("id");
        String author = x.attr("author");
        String date = x.attr("date");
        String startId = x.attr("startId");
        String endId = x.attr("endId");
        int start = x.intAttr("start", 0);
        int end = x.intAttr("end", 0);
        boolean resolved = x.boolAttr("resolved");
        String parent = x.attr("parent");
        String durableId = x.attr("durableId");
        String dateUtc = x.attr("dateUtc");
        String text = "";
        for (int ev = x.next(); ev != XmlScanner.END; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated comment");
            }
            if (ev == XmlScanner.START) {
                if ("text".equals(x.name)) {
                    text = x.elementText();
                } else {
                    x.skipElement();
                }
            }
        }
        if (id == null || id.length() == 0 || startId == null || endId == null) {
            return null;
        }
        Comment c = new Comment(id, author, date, text, resolved, startId, start, endId, end, parent);
        return durableId == null && dateUtc == null ? c : c.withDurableId(durableId, dateUtc);
    }

    private static TextStyle readStyle(XmlScanner x) {
        float size = (float) x.doubleAttr("size", 12);
        if (Float.isNaN(size) || size <= 0 || size > 1638) {
            size = 12;
        }
        int background = hex(x.attr("background"), 0xffffff);
        TextStyle s = new TextStyle(x.attr("font"), size, hex(x.attr("color"), 0x202833),
                x.boolAttr("bold"), x.boolAttr("italic"), x.boolAttr("underline"),
                x.boolAttr("strike"),
                background == 0xffffff ? TextStyle.NO_BACKGROUND : background, x.attr("link"),
                x.attr("script"), revision(x))
                .withEffects(x.intAttr("effects", 0))
                .withSpacing((float) x.doubleAttr("spacing", 0))
                .withPosition((float) x.doubleAttr("position", 0))
                .withScale(x.intAttr("scale", 100))
                .withRuby(x.attr("ruby"))
                .withEnclose(x.intAttr("enclose", TextStyle.ENCLOSE_NONE))
                .withCharStyle(x.attr("charStyle"));
        String highlight = x.attr("highlight");
        if (highlight != null && highlight.length() > 0) {
            s = s.withHighlight(highlight, s.background);
        }
        // the derived copies drop what follows them, so the record is applied last
        return s.withWrap(x.attr("wrap")).withMarkup(x.attr("markup")).withLanguage(x.attr("lang"))
                .withLinkField(x.attr("linkField")).withFormatChange(x.attr("formatChange"));
    }

    private static Revision revision(XmlScanner x) {
        String id = x.attr("revision-id");
        if (id == null || id.length() == 0) {
            return null;
        }
        return new Revision(id, x.attr("revision-kind"), x.attr("revision-author"),
                x.attr("revision-date"), x.attr("revision-name"));
    }

    private static int hex(String s, int fallback) {
        if (s == null || s.length() == 0 || s.length() > 8) {
            return fallback;
        }
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) {
                return fallback;
            }
            v = v * 16 + d;
        }
        return v & 0xffffff;
    }

    private static Table readTable(XmlScanner x, Set<String> ids) throws IOException {
        String id = id(x, ids);
        int headerRows = x.intAttr("headerRows", 0);
        int look = x.intAttr("look", Table.LOOK_DEFAULT);
        String style = x.attr("style");
        String caption = x.attr("caption");
        String description = x.attr("description");
        String styleColors = x.attr("styleColors");
        boolean rtl = "true".equals(x.attr("rtl"));
        List<List<Table.CellFormat>> formats = new ArrayList<List<Table.CellFormat>>();
        List<Float> heights = new ArrayList<Float>();
        List<List<List<Block>>> rows = new ArrayList<List<List<Block>>>();
        List<Table.Merge> merges = new ArrayList<Table.Merge>();
        List<Float> widths = new ArrayList<Float>();
        List<Integer> gridBefore = new ArrayList<Integer>();
        List<String> gridBeforeWidth = new ArrayList<String>();
        boolean anyBefore = false;
        for (int ev = x.next(); ev != XmlScanner.END; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated table " + id);
            }
            if (ev != XmlScanner.START) {
                continue;
            }
            if ("row".equals(x.name)) {
                heights.add(Float.valueOf((float) x.doubleAttr("height", 0)));
                int skip = x.intAttr("gridBefore", 0);
                gridBefore.add(Integer.valueOf(skip));
                String bw = x.attr("gridBeforeWidth");
                gridBeforeWidth.add(bw == null ? "" : bw);
                anyBefore |= skip > 0;
                List<Table.CellFormat> f = new ArrayList<Table.CellFormat>();
                formats.add(f);
                rows.add(readRow(x, ids, f));
            } else if ("col".equals(x.name)) {
                widths.add(Float.valueOf((float) x.doubleAttr("width", 0)));
                x.skipElement();
            } else if ("merge".equals(x.name)) {
                try {
                    merges.add(new Table.Merge(x.intAttr("row", -1), x.intAttr("column", -1),
                            x.intAttr("rows", 1), x.intAttr("columns", 1)));
                } catch (IllegalArgumentException e) {
                    throw damaged("Table " + id, e);
                }
                x.skipElement();
            } else {
                x.skipElement();
            }
        }
        if (rows.isEmpty()) {
            throw new IOException("Table " + id + " has no rows");
        }
        try {
            return DocxReader.withGrid(new Table(id, rows, merges, headerRows).withFormatting(formats, heights)
                    .withStyle(style).withLook(look).withAltText(caption, description)
                    .withStored(styleColors, rtl)
                    .withRowsBefore(anyBefore ? gridBefore : null, gridBeforeWidth), widths);
        } catch (IllegalArgumentException e) {
            throw damaged("Table " + id, e);
        }
    }

    private static IOException damaged(String what, IllegalArgumentException cause) {
        IOException e = new IOException(what + ": " + cause.getMessage());
        e.initCause(cause);
        return e;
    }

    private static List<List<Block>> readRow(XmlScanner x, Set<String> ids, List<Table.CellFormat> formats)
            throws IOException {
        List<List<Block>> row = new ArrayList<List<Block>>();
        for (int ev = x.next(); ev != XmlScanner.END; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated table row");
            }
            if (ev != XmlScanner.START) {
                continue;
            }
            if ("cell".equals(x.name)) {
                formats.add(new Table.CellFormat(hex(x.attr("shade"), -1),
                        x.attr("border") == null ? -1 : (float) x.doubleAttr("border", -1),
                        hex(x.attr("borderColor"), 0), x.intAttr("valign", Table.CellFormat.TOP),
                        x.attr("margin") == null ? -1 : (float) x.doubleAttr("margin", -1))
                        .withTextDirection(x.intAttr("textDirection", Table.CellFormat.HORIZONTAL))
                        .withWritingMode(x.attr("writingMode")));
                if (x.boolAttr("hideMark")) {
                    formats.set(formats.size() - 1, formats.get(formats.size() - 1).withDocxHideMark());
                }
                if (x.boolAttr("noWrap")) {
                    formats.set(formats.size() - 1, formats.get(formats.size() - 1).withDocxNoWrap());
                }
                List<Block> cell = new ArrayList<Block>();
                for (int e2 = x.next(); e2 != XmlScanner.END; e2 = x.next()) {
                    if (e2 == XmlScanner.EOF) {
                        throw new IOException("Truncated table cell");
                    }
                    if (e2 == XmlScanner.START && !block(x, cell, ids)) {
                        x.skipElement();
                    }
                }
                row.add(cell);
            } else {
                x.skipElement();
            }
        }
        return row;
    }

    private static Picture readPicture(XmlScanner x, Set<String> ids) throws IOException {
        String id = id(x, ids);
        float w = (float) x.doubleAttr("width", 0);
        float h = (float) x.doubleAttr("height", 0);
        String alt = x.attr("alt");
        String type = x.attr("type");
        String wrap = x.attr("wrap");
        String align = x.attr("align");
        float offsetY = (float) x.doubleAttr("offsetY", 0);
        float offsetX = (float) x.doubleAttr("offsetX", Double.NaN);
        float distance = (float) x.doubleAttr("distance", 9);
        String source = x.attr("source");
        PictureFormat look = PictureFormatXml.nativeRead(x.attr("format"));
        DrawingShape drawing = DrawingShape.fromNative(x.attr("shape"));
        if (drawing != null) {
            drawing = drawing.withExtra(x.attr("shapeExtra"));
        }
        StringBuilder data = new StringBuilder();
        for (int ev = x.next(); ev != XmlScanner.END; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated picture " + id);
            }
            if (ev == XmlScanner.TEXT) {
                data.append(x.text);
            } else if (ev == XmlScanner.START) {
                // A text box's story; not part of this model.
                x.skipElement();
            }
        }
        if (drawing != null) {
            return Float.isNaN(w) || Float.isNaN(h) || w <= 0 || h <= 0 ? null
                    : Picture.shape(id, drawing, w, h).withWrap(wrap, align, offsetY, distance).withOffsetX(offsetX)
                    .withDescription(alt);
        }
        if (source != null && source.length() > 0) {
            return Float.isNaN(w) || Float.isNaN(h) || w <= 0 || h <= 0 ? null
                    : Picture.linked(id, source, w, h, alt).withWrap(wrap, align, offsetY,
                            distance).withOffsetX(offsetX).withFormat(look);
        }
        byte[] bytes = Base64.decode(data.toString().trim().getBytes("US-ASCII"));
        if (bytes == null || bytes.length == 0 || Float.isNaN(w) || Float.isNaN(h) || w <= 0
                || h <= 0) {
            return null;
        }
        return new Picture(id, bytes, type, w, h, alt).withWrap(wrap, align, offsetY, distance).withOffsetX(offsetX)
                .withFormat(look);
    }
}
