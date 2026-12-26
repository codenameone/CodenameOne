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
package com.codename1.presentation;

import com.codename1.impl.office.RawXml;
import com.codename1.impl.xml.XmlOut;
import com.codename1.io.zip.ZipArchiveOutputStream;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.Table;
import com.codename1.wordprocessing.TextStyle;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;

/// PowerPoint 2007+ (`.pptx`, OOXML PresentationML). One slide master with one blank layout
/// carries the theme; every slide states its geometry and run formatting itself, so the deck
/// reads the same in any application whether or not it resolves inheritance. Charts are real
/// chart parts with literal data caches, diagrams are written as the group of shapes they
/// render to, and builds become a minimal main animation sequence.
final class PptxWriter {
    static final String NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    static final String REL_HYPERLINK = NS_R + "/hyperlink";
    private static final String NS_A = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String NS_P = "http://schemas.openxmlformats.org/presentationml/2006/main";
    private static final String NAMESPACES = " xmlns:a=\"" + NS_A + "\" xmlns:r=\"" + NS_R
            + "\" xmlns:p=\"" + NS_P + "\"";
    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
    private static final String CT = "application/vnd.openxmlformats-officedocument.";
    private static final String CT_PML = CT + "presentationml.";
    private static final String NOTES_W = "6858000";
    private static final String NOTES_H = "9144000";

    /// A relationships part being collected.
    static final class Rels {
        private final List<String[]> list = new ArrayList<String[]>();
        /// The number each slide of the deck is written as, by slide id, for links that
        /// jump to a slide; null while a slide is written on its own.
        Map<String, Integer> slides;

        /// Adds a relationship, or finds an equal one, and answers its id.
        String add(String type, String target, boolean external) {
            for (String[] r : list) {
                if (r[1].equals(type) && r[2].equals(target)) {
                    return r[0];
                }
            }
            String id = "rId" + (list.size() + 1);
            list.add(new String[] {id, type, target, external ? "1" : null});
            return id;
        }

        byte[] toBytes() throws IOException {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            XmlOut x = new XmlOut(b);
            x.raw(XML).raw("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/"
                    + "2006/relationships\">");
            for (String[] r : list) {
                x.raw("<Relationship").attr("Id", r[0]).attr("Type", r[1]).attr("Target", r[2])
                        .attr("TargetMode", r[3] != null ? "External" : null).raw("/>");
            }
            x.raw("</Relationships>");
            x.flush();
            return b.toByteArray();
        }
    }

    private final Presentation pres;
    // whether unedited elements are marked for PackagePassthrough, which only a save carrying
    // the source package asks for: the marks are comments no other file may hold
    private boolean marks;
    private final List<String[]> overrides = new ArrayList<String[]>();
    private final List<String> extensions = new ArrayList<String>();
    private final Map<Picture, String> media = new HashMap<Picture, String>();
    private final ZipArchiveOutputStream zip;
    private int charts;
    private final Map<String, String> commentAuthors = new java.util.LinkedHashMap<String, String>();
    private static final String NS_P188 = "http://schemas.microsoft.com/office/powerpoint/2018/8/main";
    static final String COMMENT_EXT = "urn:codenameone:comment";
    static final String NS_CN1C = "https://www.codenameone.com/ns/comment";
    private static final String COMMENTS_MODERN_URI = "{6950BFC3-D8DA-4A85-94F7-54DA5524770B}";

    // per-slide state
    private Rels rels;
    private Map<String, Integer> slideNumbers;
    private int nextShape;
    private final Map<String, Integer> shapeIds = new HashMap<String, Integer>();

    /// The shape ids the slide being written keeps from its source, by element id: an element
    /// read as `e<n>` is written with id n again while n is unique on the slide, so animation
    /// targets and anything else naming the shape by id stay valid across a save.
    private final Map<String, Integer> sourceIds = new HashMap<String, Integer>();
    private final Set<Integer> keptIds = new HashSet<Integer>();
    private final Map<String, Boolean> textShapes = new HashMap<String, Boolean>();

    private PptxWriter(Presentation p, OutputStream out) {
        pres = p;
        zip = new ZipArchiveOutputStream(out);
    }

    static void write(Presentation p, OutputStream out, boolean marks) throws IOException {
        PptxWriter w = new PptxWriter(p, out);
        w.marks = marks;
        w.run();
    }

    // what fingerprint folds every part the slide writes into, null while writing a file
    private CRC32 print;
    private long printLength;

    /// A hash of how `s` is written in `p`: the slide part, its relationships, its notes and
    /// the bytes of every picture it holds. The place of the slide in the deck is not part of
    /// it, so a slide that only moved still reads as unedited.
    static long fingerprint(Presentation p, Slide s) throws IOException {
        PptxWriter w = new PptxWriter(p, new OutputStream() {
            @Override
            public void write(int b) {
                // every part is hashed in put, nothing reaches the stream
            }
        });
        w.print = new CRC32();
        w.slide(s, 1);
        return (w.print.getValue() << 24) ^ w.printLength;
    }

    static String emu(float points) {
        return String.valueOf(Math.round((double) points * 12700));
    }

    static String hex(int c) {
        String h = Integer.toHexString(c & 0xffffff);
        while (h.length() < 6) {
            h = "0" + h;
        }
        return h;
    }

    private static String pct(float fraction) {
        return String.valueOf(Math.round(fraction * 100000));
    }

    private static String rel(String name) {
        return NS_R + "/" + name;
    }

    private void put(String name, Picture p) throws IOException {
        if (!p.isStreamed()) {
            put(name, p.data());
            return;
        }
        // a clip left in its package goes straight from there into the zip, never whole in memory
        InputStream in = p.openStream();
        try {
            if (print != null) {
                print.update(com.codename1.util.StringUtil.getBytes(name));
                printLength += name.length();
            } else {
                zip.putNextEntry(new ZipEntry(name));
            }
            byte[] b = new byte[65536];
            for (int n = in.read(b); n > 0; n = in.read(b)) {
                if (print != null) {
                    print.update(b, 0, n);
                    printLength += n;
                } else {
                    zip.write(b, 0, n);
                }
            }
            if (print == null) {
                zip.closeEntry();
            }
        } finally {
            in.close();
        }
    }

    private void put(String name, byte[] data) throws IOException {
        if (print != null) {
            print.update(com.codename1.util.StringUtil.getBytes(name));
            print.update(data, 0, data.length);
            printLength += name.length() + data.length;
            return;
        }
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    private void part(String name, String contentType, ByteArrayOutputStream b, XmlOut x)
            throws IOException {
        x.flush();
        put(name, b.toByteArray());
        overrides.add(new String[] {"/" + name, contentType});
    }

    private static String relsName(String part) {
        int slash = part.lastIndexOf('/');
        return part.substring(0, slash + 1) + "_rels/" + part.substring(slash + 1) + ".rels";
    }

    private void run() throws IOException {
        Rels presRels = new Rels();
        presRels.add(rel("slideMaster"), "slideMasters/slideMaster1.xml", false);
        boolean anyNotes = false;
        for (Slide s : pres.slides) {
            anyNotes |= s.notes != null && !s.notes.isEmpty();
        }
        List<String> slideRels = new ArrayList<String>();
        slideNumbers = new HashMap<String, Integer>();
        for (int i = 0; i < pres.slides.size(); i++) {
            slideNumbers.put(pres.slides.get(i).id, Integer.valueOf(i + 1));
        }
        planNarration();
        for (int i = 0; i < pres.slides.size(); i++) {
            Slide s = pres.slides.get(i);
            slideRels.add(presRels.add(rel("slide"), "slides/slide" + (i + 1) + ".xml", false));
            slide(s, i + 1);
        }
        String notesMasterRel = null;
        if (anyNotes) {
            notesMasterRel = presRels.add(rel("notesMaster"), "notesMasters/notesMaster1.xml",
                    false);
            notesMaster();
        }
        if (!commentAuthors.isEmpty()) {
            presRels.add("http://schemas.microsoft.com/office/2018/10/relationships/authors",
                    "authors.xml", false);
            commentAuthors();
        }
        presRels.add(rel("presProps"), "presProps.xml", false);
        presRels.add(rel("viewProps"), "viewProps.xml", false);
        presRels.add(rel("theme"), "theme/theme1.xml", false);
        presRels.add(rel("tableStyles"), "tableStyles.xml", false);
        presentation(slideRels, notesMasterRel);
        put("ppt/_rels/presentation.xml.rels", presRels.toBytes());
        master();
        theme("ppt/theme/theme1.xml");
        simpleParts();
        contentTypes();
        zip.finish();
    }

    private void presentation(List<String> slideRels, String notesMasterRel) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut x = new XmlOut(b);
        x.raw(XML).raw("<p:presentation").raw(NAMESPACES).raw(" saveSubsetFonts=\"1\">")
                .raw("<p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/>"
                        + "</p:sldMasterIdLst>");
        if (notesMasterRel != null) {
            x.raw("<p:notesMasterIdLst><p:notesMasterId").attr("r:id", notesMasterRel)
                    .raw("/></p:notesMasterIdLst>");
        }
        if (!slideRels.isEmpty()) {
            x.raw("<p:sldIdLst>");
            for (int i = 0; i < slideRels.size(); i++) {
                x.raw("<p:sldId").attr("id", 256 + i).attr("r:id", slideRels.get(i)).raw("/>");
            }
            x.raw("</p:sldIdLst>");
        }
        long cx = Math.max(914400, Math.min(51206400, Math.round((double) pres.width * 12700)));
        long cy = Math.max(914400, Math.min(51206400, Math.round((double) pres.height * 12700)));
        x.raw("<p:sldSz").attr("cx", String.valueOf(cx)).attr("cy", String.valueOf(cy))
                .raw("/><p:notesSz").attr("cx", NOTES_W).attr("cy", NOTES_H)
                .raw("/>");
        narrationTable(x);
        x.raw("</p:presentation>");
        part("ppt/presentation.xml", CT_PML + "presentation.main+xml", b, x);
    }

    private static void emptyTree(XmlOut x) throws IOException {
        x.raw("<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>"
                + "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/>"
                + "<a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>");
    }

    private static String colorMap(String tag) {
        return "<" + tag + " bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\""
                + " accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\""
                + " accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>";
    }

    private void txStyle(XmlOut x, String tag, Slide master, String role) throws IOException {
        TextFrame text = null;
        for (int i = 0; master != null && text == null && i < master.elements.size(); i++) {
            SlideElement e = master.elements.get(i);
            if (e instanceof ShapeElement && role.equals(((ShapeElement) e).placeholder)) {
                text = ((ShapeElement) e).text;
            }
        }
        TextStyle[] levels = new TextStyle[9];
        for (int i = 0; text != null && i < text.blocks.size(); i++) {
            if (text.blocks.get(i) instanceof Paragraph) {
                Paragraph p = (Paragraph) text.blocks.get(i);
                int lvl = Math.max(0, Math.min(8, p.listLevel));
                if (levels[lvl] == null && p.text.runCount() > 0) {
                    levels[lvl] = p.text.runStyle(0);
                }
            }
        }
        x.raw("<").raw(tag).raw(">");
        for (int i = 0; i < levels.length; i++) {
            if (levels[i] != null) {
                x.raw("<a:lvl" + (i + 1) + "pPr>");
                PptxText.runProperties(x, "a:defRPr", levels[i], rels);
                x.raw("</a:lvl" + (i + 1) + "pPr>");
            }
        }
        x.raw("</").raw(tag).raw(">");
    }

    private void master() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut x = new XmlOut(b);
        Slide m = pres.getMaster();
        rels = new Rels();
        rels.slides = slideNumbers;
        // the layouts are rId1 on, as sldLayoutIdLst says, before any part the artwork adds
        rels.add(rel("slideLayout"), "../slideLayouts/slideLayout1.xml", false);
        for (int i = 0; i < pres.getLayouts().size(); i++) {
            rels.add(rel("slideLayout"), "../slideLayouts/slideLayout" + (i + 2) + ".xml", false);
        }
        nextShape = 2;
        shapeIds.clear();
        textShapes.clear();
        sourceIds.clear();
        keptIds.clear();
        x.raw(XML).raw("<p:sldMaster").raw(NAMESPACES).raw("><p:cSld");
        if (m != null) {
            x.attr("name", m.layout);
        }
        x.raw("><p:bg><p:bgPr>");
        // the deck's own master: its background, placeholders and artwork
        if (m != null && m.background != null && m.background.kind != Fill.NONE) {
            fill(x, m.background);
        } else {
            x.raw("<a:solidFill><a:schemeClr val=\"bg1\"/></a:solidFill>");
        }
        x.raw("<a:effectLst/></p:bgPr></p:bg><p:spTree>");
        emptyTree(x);
        if (m != null) {
            for (SlideElement e : m.elements) {
                element(x, e);
            }
        }
        x.raw("</p:spTree></p:cSld>").raw(colorMap("p:clrMap"))
                .raw("<p:sldLayoutIdLst>");
        // the blank layout is rId1; the deck's own layouts follow it, one rel each
        for (int i = 0; i <= pres.getLayouts().size(); i++) {
            x.raw("<p:sldLayoutId").attr("id", String.valueOf(2147483649L + i))
                    .attr("r:id", "rId" + (i + 1)).raw("/>");
        }
        x.raw("</p:sldLayoutIdLst><p:txStyles>");
        // the master's title and body placeholders carry the deck's text styles: the first
        // run of each level is that level's default, which layouts and slides inherit
        txStyle(x, "p:titleStyle", m, ShapeElement.TITLE);
        txStyle(x, "p:bodyStyle", m, ShapeElement.BODY);
        x.raw("<p:otherStyle/></p:txStyles></p:sldMaster>");
        part("ppt/slideMasters/slideMaster1.xml", CT_PML + "slideMaster+xml", b, x);
        Rels r = rels;
        r.add(rel("theme"), "../theme/theme1.xml", false);
        put("ppt/slideMasters/_rels/slideMaster1.xml.rels", r.toBytes());

        b = new ByteArrayOutputStream();
        x = new XmlOut(b);
        x.raw(XML).raw("<p:sldLayout").raw(NAMESPACES)
                .raw(" type=\"blank\" preserve=\"1\"><p:cSld name=\"Blank\"><p:spTree>");
        emptyTree(x);
        x.raw("</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>"
                + "</p:sldLayout>");
        part("ppt/slideLayouts/slideLayout1.xml", CT_PML + "slideLayout+xml", b, x);
        r = new Rels();
        r.add(rel("slideMaster"), "../slideMasters/slideMaster1.xml", false);
        put("ppt/slideLayouts/_rels/slideLayout1.xml.rels", r.toBytes());
        for (int i = 0; i < pres.getLayouts().size(); i++) {
            layout(pres.getLayouts().get(i), i + 2);
        }
    }

    // one of the deck's own layouts: its background, its placeholders (shapes with a role,
    // written with their p:ph) and its artwork
    private void layout(Slide l, int n) throws IOException {
        rels = new Rels();
        rels.slides = slideNumbers;
        rels.add(rel("slideMaster"), "../slideMasters/slideMaster1.xml", false);
        nextShape = 2;
        shapeIds.clear();
        textShapes.clear();
        sourceIds.clear();
        keptIds.clear();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut x = new XmlOut(b);
        x.raw(XML).raw("<p:sldLayout").raw(NAMESPACES).raw(" preserve=\"1\"><p:cSld")
                .attr("name", l.layout).raw(">");
        if (l.background != null && l.background.kind != Fill.NONE) {
            x.raw("<p:bg><p:bgPr>");
            fill(x, l.background);
            x.raw("<a:effectLst/></p:bgPr></p:bg>");
        }
        x.raw("<p:spTree>");
        emptyTree(x);
        for (SlideElement e : l.elements) {
            // what the layout copied from the master is the master's to write
            if (pres.getMaster() == null || !e.id.startsWith(SlideLayouts.ART)) {
                element(x, e);
            }
        }
        x.raw("</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>"
                + "</p:sldLayout>");
        String name = "ppt/slideLayouts/slideLayout" + n + ".xml";
        part(name, CT_PML + "slideLayout+xml", b, x);
        put(relsName(name), rels.toBytes());
    }

    private void notesMaster() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut x = new XmlOut(b);
        x.raw(XML).raw("<p:notesMaster").raw(NAMESPACES).raw("><p:cSld><p:spTree>");
        emptyTree(x);
        x.raw("</p:spTree></p:cSld>").raw(colorMap("p:clrMap")).raw("</p:notesMaster>");
        part("ppt/notesMasters/notesMaster1.xml", CT_PML + "notesMaster+xml", b, x);
        Rels r = new Rels();
        r.add(rel("theme"), "../theme/theme2.xml", false);
        put("ppt/notesMasters/_rels/notesMaster1.xml.rels", r.toBytes());
        theme("ppt/theme/theme2.xml");
    }

    private void theme(String name) throws IOException {
        Theme t = pres.theme;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut x = new XmlOut(b);
        x.raw(XML).raw("<a:theme xmlns:a=\"" + NS_A + "\"").attr("name", t.name)
                .raw("><a:themeElements><a:clrScheme").attr("name", t.name).raw(">");
        for (int i = 0; i < Theme.NAMES.length; i++) {
            x.raw("<a:").raw(Theme.NAMES[i]).raw("><a:srgbClr").attr("val", hex(t.color(i)))
                    .raw("/></a:").raw(Theme.NAMES[i]).raw(">");
        }
        x.raw("</a:clrScheme><a:fontScheme").attr("name", t.name).raw(">");
        fonts(x, "a:majorFont", t.majorFont);
        fonts(x, "a:minorFont", t.minorFont);
        x.raw("</a:fontScheme><a:fmtScheme name=\"Codename One\"><a:fillStyleLst>");
        String solid = "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>";
        x.raw(solid).raw(solid).raw(solid).raw("</a:fillStyleLst><a:lnStyleLst>");
        for (int i = 1; i <= 3; i++) {
            x.raw("<a:ln").attr("w", 9525 * i).raw(">").raw(solid).raw("</a:ln>");
        }
        x.raw("</a:lnStyleLst><a:effectStyleLst>");
        for (int i = 0; i < 3; i++) {
            x.raw("<a:effectStyle><a:effectLst/></a:effectStyle>");
        }
        x.raw("</a:effectStyleLst><a:bgFillStyleLst>").raw(solid).raw(solid).raw(solid)
                .raw("</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>");
        x.flush();
        String src = t.source();
        Theme was = t.original();
        if (src != null && was != null && src.indexOf("<a:clrScheme") >= 0
                && src.indexOf("<a:fontScheme") >= 0) {
            // the part the deck was read from, with only what was edited put in
            String made = new String(b.toByteArray(), "UTF-8");
            String out = src;
            if (!java.util.Arrays.equals(colorsOf(was), colorsOf(t))) {
                out = RawXml.replace(out, "a:clrScheme", RawXml.element(made, "a:clrScheme"));
            }
            if (!was.majorFont.equals(t.majorFont) || !was.minorFont.equals(t.minorFont)) {
                out = RawXml.replace(out, "a:fontScheme", RawXml.element(made, "a:fontScheme"));
            }
            b.reset();
            byte[] o = out.getBytes("UTF-8");
            b.write(o, 0, o.length);
        }
        part(name, CT + "theme+xml", b, x);
    }

    private static int[] colorsOf(Theme t) {
        int[] c = new int[Theme.NAMES.length];
        for (int i = 0; i < c.length; i++) {
            c[i] = t.color(i);
        }
        return c;
    }

    private static void fonts(XmlOut x, String tag, String face) throws IOException {
        x.raw("<").raw(tag).raw("><a:latin").attr("typeface", face == null ? "Arial" : face)
                .raw("/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></").raw(tag).raw(">");
    }

    /// A GUID derived from text: PowerPoint wants GUIDs, and the same text must give the same one.
    private static String guid(String s) {
        int h1 = s.hashCode();
        int h2 = (s + "#2").hashCode();
        int h3 = (s + "#3").hashCode();
        int h4 = (s + "#4").hashCode();
        String a = hex8(h1);
        String b = hex8(h2);
        String c = hex8(h3);
        String d = hex8(h4);
        return "{" + a + "-" + b.substring(0, 4) + "-4" + b.substring(5) + "-8" + c.substring(1, 4) + "-"
                + c.substring(4) + d + "}";
    }

    private static String hex8(int v) {
        // digit by digit: toUpperCase folds by the device's locale
        StringBuilder h = new StringBuilder(8);
        for (int shift = 28; shift >= 0; shift -= 4) {
            h.append("0123456789ABCDEF".charAt((v >>> shift) & 0xf));
        }
        return h.toString();
    }

    private static boolean isGuid(String s) {
        if (s == null || s.length() != 38 || s.charAt(0) != '{' || s.charAt(37) != '}') {
            return false;
        }
        for (int i = 1; i < 37; i++) {
            char c = s.charAt(i);
            boolean dash = i == 9 || i == 14 || i == 19 || i == 24;
            if (dash ? c != '-' : Character.digit(c, 16) < 0) {
                return false;
            }
        }
        return true;
    }

    private static String commentGuid(String id) {
        return isGuid(id) ? id : guid(id);
    }

    private String authorGuid(String name) {
        String g = commentAuthors.get(name);
        if (g == null) {
            g = guid("author:" + name);
            commentAuthors.put(name, g);
        }
        return g;
    }

    private static String commentDate(String d) {
        return d == null || d.length() == 0 ? "1970-01-01T00:00:00.000" : d;
    }

    private void commentBody(XmlOut x, String text) throws IOException {
        x.raw("<p188:txBody><a:bodyPr/><a:lstStyle/>");
        int from = 0;
        while (true) {
            int nl = text.indexOf('\n', from);
            String line = nl < 0 ? text.substring(from) : text.substring(from, nl);
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            x.raw("<a:p><a:r><a:rPr lang=\"en-US\"/><a:t>").text(line, false).raw("</a:t></a:r></a:p>");
            if (nl < 0) {
                break;
            }
            from = nl + 1;
        }
        x.raw("</p188:txBody>");
    }

    private void commentExt(XmlOut x, SlideComment c) throws IOException {
        x.raw("<p188:extLst><p:ext").attr("uri", COMMENT_EXT).raw("><cn1c:m xmlns:cn1c=\"" + NS_CN1C + "\"")
                .attr("id", c.id).attr("date", c.date).attr("element", c.elementId)
                .attr("parent", c.parentId).raw("/></p:ext></p188:extLst>");
    }

    private void comments(Slide s, int n) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut x = new XmlOut(b);
        x.raw(XML).raw("<p188:cmLst").raw(NAMESPACES).raw(" xmlns:p188=\"" + NS_P188 + "\">");
        List<SlideComment> all = s.getComments();
        for (SlideComment c : all) {
            if (c.parentId != null) {
                continue;
            }
            x.raw("<p188:cm").attr("id", commentGuid(c.id)).attr("authorId", authorGuid(c.author))
                    .attr("created", commentDate(c.date)).attr("status", c.resolved ? "resolved" : "active")
                    .raw(">");
            String sldMk = "<pc:docMk/><pc:sldMk cId=\"0\" sldId=\"" + (255 + n) + "\"/>";
            Integer shape = c.elementId == null ? null : shapeIds.get(c.elementId);
            if (shape == null) {
                x.raw("<pc:sldMkLst xmlns:pc=\"http://schemas.microsoft.com/office/powerpoint/2013/main/command\">"
                        + sldMk + "</pc:sldMkLst>");
            } else {
                x.raw("<ac:deMkLst xmlns:ac=\"http://schemas.microsoft.com/office/drawing/2013/main/command\""
                        + " xmlns:pc=\"http://schemas.microsoft.com/office/powerpoint/2013/main/command\">"
                        + sldMk + "<ac:spMk").attr("id", shape.intValue()).raw(" creationId=\"" + guid("sp" + shape)
                        + "\"/></ac:deMkLst>");
            }
            x.raw("<p188:pos").attr("x", emu((float) c.x)).attr("y", emu((float) c.y)).raw("/>");
            boolean replies = false;
            for (SlideComment r : all) {
                if (c.id.equals(r.parentId)) {
                    if (!replies) {
                        x.raw("<p188:replyLst>");
                        replies = true;
                    }
                    x.raw("<p188:reply").attr("id", commentGuid(r.id)).attr("authorId", authorGuid(r.author))
                            .attr("created", commentDate(r.date)).raw(">");
                    commentBody(x, r.text);
                    commentExt(x, r);
                    x.raw("</p188:reply>");
                }
            }
            if (replies) {
                x.raw("</p188:replyLst>");
            }
            commentBody(x, c.text);
            commentExt(x, c);
            x.raw("</p188:cm>");
        }
        x.raw("</p188:cmLst>");
        part("ppt/comments/modernComment_" + n + ".xml", "application/vnd.ms-powerpoint.comments+xml", b, x);
    }

    private void commentAuthors() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut x = new XmlOut(b);
        x.raw(XML).raw("<p188:authorLst").raw(NAMESPACES).raw(" xmlns:p188=\"" + NS_P188 + "\">");
        for (Map.Entry<String, String> e : commentAuthors.entrySet()) {
            String name = e.getKey();
            char first = name.length() == 0 ? ' ' : name.charAt(0);
            String initials = first >= 'a' && first <= 'z' ? String.valueOf((char) (first - 32))
                    : name.length() == 0 ? "" : name.substring(0, 1);
            x.raw("<p188:author").attr("id", e.getValue()).attr("name", name).attr("initials", initials)
                    .attr("userId", name).attr("providerId", "None").raw("/>");
        }
        x.raw("</p188:authorLst>");
        part("ppt/authors.xml", "application/vnd.ms-powerpoint.authors+xml", b, x);
    }

    private void simpleParts() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut x = new XmlOut(b);
        x.raw(XML).raw("<p:presentationPr").raw(NAMESPACES).raw("/>");
        part("ppt/presProps.xml", CT_PML + "presProps+xml", b, x);
        b = new ByteArrayOutputStream();
        x = new XmlOut(b);
        x.raw(XML).raw("<p:viewPr").raw(NAMESPACES).raw("/>");
        part("ppt/viewProps.xml", CT_PML + "viewProps+xml", b, x);
        b = new ByteArrayOutputStream();
        x = new XmlOut(b);
        x.raw(XML).raw("<a:tblStyleLst xmlns:a=\"" + NS_A + "\""
                + " def=\"{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}\"/>");
        part("ppt/tableStyles.xml", CT_PML + "tableStyles+xml", b, x);
        b = new ByteArrayOutputStream();
        x = new XmlOut(b);
        x.raw(XML).raw("<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/"
                + "2006/metadata/core-properties\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\">");
        x.raw("<dc:title>").text(pres.title == null ? "" : pres.title, false).raw("</dc:title>");
        x.raw("</cp:coreProperties>");
        part("docProps/core.xml", "application/vnd.openxmlformats-package.core-properties+xml",
                b, x);
        b = new ByteArrayOutputStream();
        x = new XmlOut(b);
        x.raw(XML).raw("<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/"
                + "2006/extended-properties\"><Application>Codename One</Application><Slides>")
                .raw(pres.slides.size()).raw("</Slides></Properties>");
        part("docProps/app.xml", CT + "extended-properties+xml", b, x);
        Rels r = new Rels();
        r.add(rel("officeDocument"), "ppt/presentation.xml", false);
        r.add("http://schemas.openxmlformats.org/package/2006/relationships/metadata/"
                + "core-properties", "docProps/core.xml", false);
        r.add(rel("extended-properties"), "docProps/app.xml", false);
        put("_rels/.rels", r.toBytes());
    }

    private void contentTypes() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut x = new XmlOut(b);
        x.raw(XML).raw("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/"
                + "content-types\"><Default Extension=\"rels\" ContentType=\"application/"
                + "vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\""
                + " ContentType=\"application/xml\"/>");
        for (String ext : extensions) {
            x.raw("<Default").attr("Extension", ext).attr("ContentType", mimeOf(ext)).raw("/>");
        }
        for (String[] o : overrides) {
            x.raw("<Override").attr("PartName", o[0]).attr("ContentType", o[1]).raw("/>");
        }
        x.raw("</Types>");
        x.flush();
        put("[Content_Types].xml", b.toByteArray());
    }

    private static String mimeOf(String ext) {
        if ("jpeg".equals(ext)) {
            return "image/jpeg";
        }
        if ("svg".equals(ext)) {
            return "image/svg+xml";
        }
        if ("mp4".equals(ext) || "mov".equals(ext)) {
            return "mp4".equals(ext) ? "video/mp4" : "video/quicktime";
        }
        if ("mp3".equals(ext)) {
            return "audio/mpeg";
        }
        if ("wav".equals(ext)) {
            return "audio/wav";
        }
        if ("m4a".equals(ext)) {
            return "audio/mp4";
        }
        return "bin".equals(ext) ? "application/octet-stream" : "image/" + ext;
    }

    private static String extensionOf(String mime) {
        if (mime == null) {
            return "bin";
        }
        String m = mime.trim();
        if ("image/jpeg".equalsIgnoreCase(m) || "image/jpg".equalsIgnoreCase(m)) {
            return "jpeg";
        }
        if ("image/png".equalsIgnoreCase(m)) {
            return "png";
        }
        if ("image/gif".equalsIgnoreCase(m)) {
            return "gif";
        }
        if ("image/bmp".equalsIgnoreCase(m)) {
            return "bmp";
        }
        if ("image/tiff".equalsIgnoreCase(m)) {
            return "tiff";
        }
        if ("video/mp4".equalsIgnoreCase(m)) {
            return "mp4";
        }
        if ("video/quicktime".equalsIgnoreCase(m)) {
            return "mov";
        }
        if ("audio/mpeg".equalsIgnoreCase(m)) {
            return "mp3";
        }
        if ("audio/mp4".equalsIgnoreCase(m) || "audio/x-m4a".equalsIgnoreCase(m)
                || "audio/m4a".equalsIgnoreCase(m) || "audio/aac".equalsIgnoreCase(m)) {
            return "m4a";
        }
        if ("audio/wav".equalsIgnoreCase(m) || "audio/x-wav".equalsIgnoreCase(m)) {
            return "wav";
        }
        if ("audio/quicktime".equalsIgnoreCase(m)) {
            return "mov";
        }
        return "image/svg+xml".equalsIgnoreCase(m) ? "svg" : "bin";
    }

    /// The relationship id of a picture from the current part, writing its media once.
    private static final String MEDIA_REL = "http://schemas.microsoft.com/office/2007/relationships/media";

    // the target of a clip from a slide, writing its bytes once
    private String clip(Picture p, String own) throws IOException {
        String target = media.get(p);
        if (target == null) {
            String ext = extensionOf(p.mimeType);
            if ("bin".equals(ext) && own != null) {
                // a clip whose MIME type says nothing (an OpenDocument sound) keeps its own extension
                ext = own;
            }
            if (!extensions.contains(ext)) {
                extensions.add(ext);
            }
            target = "media/media" + (media.size() + 1) + "." + ext;
            media.put(p, target);
            put("ppt/" + target, p);
        }
        return "../" + target;
    }

    private String picture(Picture p) throws IOException {
        if (p.isLinked()) {
            return rels.add(rel("image"), p.source, true);
        }
        String target = media.get(p);
        if (target == null) {
            String ext = extensionOf(p.mimeType);
            if (!extensions.contains(ext)) {
                extensions.add(ext);
            }
            target = "media/image" + (media.size() + 1) + "." + ext;
            media.put(p, target);
            put("ppt/" + target, p);
        }
        return rels.add(rel("image"), "../" + target, false);
    }

    // ------------------------------------------------------------------ narration

    /// The URI of the presentation extension holding a recorded narration's exact timeline.
    static final String NARRATION_EXT = "{6E1C9B52-0F3D-4C8A-9B7E-3A5D2C1F4E80}";
    /// The namespace of the elements inside that extension.
    static final String NARRATION_NS = "http://www.codenameone.com/office/narration";

    // the transparent 1x1 PNG a narration's hidden sound shape shows, as PowerPoint's own
    // narration shapes show a speaker icon off the slide
    private static final byte[] NARRATION_ICON = {-119, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13,
        73, 72, 68, 82, 0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0, 31, 21, -60, -119, 0, 0, 0, 11, 73,
        68, 65, 84, 120, -100, 99, 96, 0, 2, 0, 0, 5, 0, 1, 122, 94, -85, 63, 0, 0, 0, 0, 73, 69,
        78, 68, -82, 66, 96, -126};
    private Picture narrationIcon;
    // per slide (by index): {audio segment, delay from the slide's arrival, offset into the
    // segment}, each a hidden sound shape on that slide
    private List<List<long[]>> narrationPlan;
    // per slide (by index): how long its first visit lasted in the recording, or -1
    private int[] narrationAdvance;
    // the narration shapes the slide being written holds: {shape id, delay, offset}
    private final List<long[]> narrationNodes = new ArrayList<long[]>();

    // A recording is written twice. PowerPoint's own view of it, which PowerPoint plays: each
    // slide advances after the time its first visit took (advTm) and carries a hidden sound
    // shape per narration segment heard on it, flagged isNarration in the slide's timing and
    // started there after a delay, from an offset into the segment. The audio is AAC and the
    // tree has no encoder, so a segment that spans slides is never cut: the whole segment is
    // stored once and every slide it is heard on plays it from its own offset. And the exact
    // timeline -- every step with its build, revisits included, and each segment's start --
    // in an extension of presentation.xml, which the reader prefers, since advTm alone cannot
    // say when builds were taken or that a slide was shown twice.
    private void planNarration() {
        Recording r = pres.getRecording();
        if (r == null || pres.slides.isEmpty()) {
            return;
        }
        int count = pres.slides.size();
        narrationPlan = new ArrayList<List<long[]>>();
        for (int i = 0; i < count; i++) {
            narrationPlan.add(new ArrayList<long[]>());
        }
        narrationAdvance = new int[count];
        for (int i = 0; i < count; i++) {
            narrationAdvance[i] = -1;
        }
        // the visits: runs of steps on one slide, {slide index, start, end}
        List<long[]> visits = new ArrayList<long[]>();
        for (int i = 0; i < r.steps(); i++) {
            Integer number = slideNumbers.get(r.stepSlide(i));
            if (number == null) {
                continue;
            }
            long index = number.intValue() - 1;
            long[] last = visits.isEmpty() ? null : visits.get(visits.size() - 1);
            if (last != null && last[0] == index) {
                continue;
            }
            if (last != null) {
                last[2] = r.stepAt(i);
            }
            visits.add(new long[] {index, r.stepAt(i), Math.max(r.duration, r.stepAt(i))});
        }
        boolean[] seen = new boolean[count];
        List<long[]> first = new ArrayList<long[]>();
        for (int i = 0; i < visits.size(); i++) {
            long[] v = visits.get(i);
            int index = (int) v[0];
            if (!seen[index]) {
                seen[index] = true;
                first.add(v);
                // the last visit runs to the end of the recording: the show stays there
                narrationAdvance[index] = i == visits.size() - 1 ? -1
                        : (int) Math.min(Integer.MAX_VALUE, v[2] - v[1]);
            }
        }
        for (int a = 0; a < r.audioSegments(); a++) {
            long start = r.audioAt(a);
            long end = a + 1 < r.audioSegments() ? r.audioAt(a + 1) : Long.MAX_VALUE;
            boolean placed = false;
            for (long[] v : first) {
                if (v[2] > start && v[1] < end || v[1] == start) {
                    narrationPlan.get((int) v[0]).add(new long[] {a, Math.max(0, start - v[1]),
                            Math.max(0, v[1] - start)});
                    placed = true;
                }
            }
            if (!placed) {
                narrationPlan.get(first.isEmpty() ? 0 : (int) first.get(0)[0])
                        .add(new long[] {a, first.isEmpty() ? start : 0, 0});
            }
        }
    }

    // the transition of slide n, advancing after its first visit's length in the recording;
    // the recorded timing replaces the transition's own markup, which would say otherwise
    private Transition narrationAdvance(Slide s, int n) {
        Transition t = s.transition;
        if (narrationAdvance == null || narrationAdvance[n - 1] < 0) {
            return t;
        }
        return (t == null ? Transition.DEFAULT : t).withAdvanceAfter(narrationAdvance[n - 1]);
    }

    // the hidden sound shapes of slide n, off the slide's left edge
    private void narrationShapes(XmlOut x, int n) throws IOException {
        narrationNodes.clear();
        if (narrationPlan == null) {
            return;
        }
        Recording r = pres.getRecording();
        for (long[] item : narrationPlan.get(n - 1)) {
            Picture clip = r.audio((int) item[0]);
            if (clip == null) {
                continue;
            }
            String target = clip(clip, null);
            String link = rels.add(rel("audio"), target, false);
            String embed = rels.add(MEDIA_REL, target, false);
            while (keptIds.contains(Integer.valueOf(nextShape))) {
                nextShape++;
            }
            int id = nextShape++;
            narrationNodes.add(new long[] {id, item[1], item[2]});
            x.raw("<p:pic><p:nvPicPr><p:cNvPr").attr("id", id)
                    .attr("name", "Narration " + (item[0] + 1)).raw("/><p:cNvPicPr><a:picLocks"
                    + " noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr><a:audioFile")
                    .attr("r:link", link).raw("/><p:extLst><p:ext uri=\"{DAA4B4D4-6D71-4841-9C94-"
                    + "3DA8B5FE2B6C}\"><p14:media xmlns:p14=\"http://schemas.microsoft.com/office/"
                    + "powerpoint/2010/main\"").attr("r:embed", embed)
                    .raw("/></p:ext></p:extLst></p:nvPr></p:nvPicPr><p:blipFill>");
            if (narrationIcon == null) {
                narrationIcon = new Picture("narration-icon", NARRATION_ICON, "image/png", 1, 1, null);
            }
            blip(x, narrationIcon);
            x.raw("<a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr><a:xfrm><a:off"
                    + " x=\"-609600\" y=\"0\"/><a:ext cx=\"304800\" cy=\"304800\"/></a:xfrm>"
                    + "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:pic>");
        }
    }

    // the exact timeline, as an extension of presentation.xml
    private void narrationTable(XmlOut x) throws IOException {
        Recording r = pres.getRecording();
        if (r == null || narrationPlan == null) {
            return;
        }
        x.raw("<p:extLst><p:ext").attr("uri", NARRATION_EXT).raw("><cn1n:recording")
                .attr("xmlns:cn1n", NARRATION_NS).attr("duration", String.valueOf(r.duration))
                .raw(">");
        for (int i = 0; i < r.steps(); i++) {
            Integer number = slideNumbers.get(r.stepSlide(i));
            if (number != null) {
                x.raw("<cn1n:step").attr("at", String.valueOf(r.stepAt(i)))
                        .attr("slide", number.toString()).attr("build", r.stepBuild(i)).raw("/>");
            }
        }
        // the advance each slide had before the recording's timing replaced it, for the reader
        for (int i = 0; i < narrationAdvance.length; i++) {
            if (narrationAdvance[i] >= 0) {
                Transition t = pres.slides.get(i).transition;
                x.raw("<cn1n:advance").attr("slide", i + 1).attr("ms", narrationAdvance[i])
                        .attr("was", t == null ? -1 : t.advanceAfter).raw("/>");
            }
        }
        for (int a = 0; a < r.audioSegments(); a++) {
            Picture clip = r.audio(a);
            if (clip != null) {
                // clip() wrote the media while writing the slides; this only looks it up
                x.raw("<cn1n:audio").attr("at", String.valueOf(r.audioAt(a)))
                        .attr("target", clip(clip, null).substring(3)).raw("/>");
            }
        }
        x.raw("</cn1n:recording></p:ext></p:extLst>");
    }

    // ------------------------------------------------------------------ slides

    /// `s` with every character but ASCII letters and digits written as `%` and four hex
    /// digits, so it can sit inside an XML comment.
    static String commentSafe(String s) {
        StringBuilder b = new StringBuilder(s.length() * 2);
        String hex = "0123456789abcdef";
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
                b.append(c);
            } else {
                b.append('%').append(hex.charAt((c >> 12) & 15)).append(hex.charAt((c >> 8) & 15))
                        .append(hex.charAt((c >> 4) & 15)).append(hex.charAt(c & 15));
            }
        }
        return b.toString();
    }

    private void slide(Slide s, int n) throws IOException {
        rels = new Rels();
        rels.slides = slideNumbers;
        nextShape = 2;
        shapeIds.clear();
        textShapes.clear();
        sourceIds.clear();
        keptIds.clear();
        // the slide's own shapes first: a copy taken from the layout must not take their ids
        keepSourceIds(s.elements, false);
        keepSourceIds(s.elements, true);
        // a slide on one of the deck's own layouts refers to it and leaves the layout's
        // artwork to it, as PowerPoint does; any other slide is on the blank layout
        // (a slide read from a package does too, so a save of its own keeps the link; a save
        // over that package resolves the cn1-layout mark below to the source layout instead)
        int own = pres.getLayouts().indexOf(pres.getLayout(s.layout));
        rels.add(rel("slideLayout"), "../slideLayouts/slideLayout" + (own < 0 ? 1 : own + 2)
                + ".xml", false);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut x = new XmlOut(b);
        // A slide that inherits nothing from its layout and master says so: a save
        // carries the source's real layouts and masters, whose shapes would
        // otherwise appear on a slide that hid them (showMasterSp="0").
        boolean inherits = own >= 0;
        for (SlideElement e : s.elements) {
            if (e.inherited) {
                inherits = true;
                break;
            }
        }
        x.raw(XML).raw("<p:sld").raw(NAMESPACES).attr("show", s.hidden ? "0" : null)
                .attr("showMasterSp", inherits ? null : "0")
                .raw("><p:cSld>");
        if (s.background != null && s.background.kind != Fill.NONE) {
            x.raw("<p:bg><p:bgPr>");
            fill(x, s.background);
            x.raw("<a:effectLst/></p:bgPr></p:bg>");
        }
        x.raw("<p:spTree>");
        emptyTree(x);
        // The layout this slide was read with and the elements taken from it, marked for a save
        // over the source package (PackagePassthrough), which keeps the source layouts: there
        // the slide refers to its own layout again and these copies go. Comments, so a package
        // written on its own is complete as it stands.
        if (s.layout != null) {
            x.raw("<!--cn1-layout ").raw(commentSafe(s.layout)).raw("-->");
        }
        boolean open = false;
        for (SlideElement e : s.elements) {
            if (own >= 0 && e.id.startsWith(SlideLayouts.ART)) {
                continue;
            }
            if (e.inherited != open) {
                x.raw(open ? "<!--/cn1-inherited-->" : "<!--cn1-inherited-->");
                open = e.inherited;
            }
            element(x, e);
        }
        if (open) {
            x.raw("<!--/cn1-inherited-->");
        }
        narrationShapes(x, n);
        x.raw("</p:spTree></p:cSld>");
        String[] map = s.getColorMapOverride();
        if (map == null) {
            x.raw("<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>");
        } else {
            x.raw("<p:clrMapOvr><a:overrideClrMapping");
            for (int i = 0; i < map.length; i++) {
                x.attr(Slide.COLOR_MAP_KEYS[i], map[i]);
            }
            x.raw("/></p:clrMapOvr>");
        }
        String commentRel = null;
        if (!s.getComments().isEmpty() && !(marks && s.commentsRead)) {
            commentRel = rels.add("http://schemas.microsoft.com/office/2018/10/relationships/comments",
                    "../comments/modernComment_" + n + ".xml", false);
        }
        transition(x, narrationAdvance(s, n));
        // builds unedited since the read: a save over the source package (PackagePassthrough)
        // puts the source's own timing here, which holds what the builds do not
        if (s.isTimingUneditedSinceRead()) {
            x.raw("<!--cn1-timing-read-->");
        }
        PptxTiming.write(x, s.builds, shapeIds, textShapes, narrationNodes, pres.width,
                pres.height);
        if (commentRel != null) {
            x.raw("<p:extLst><p:ext").attr("uri", COMMENTS_MODERN_URI).raw("><p188:commentRel xmlns:p188=\""
                    + NS_P188 + "\"").attr("r:id", commentRel).raw("/></p:ext></p:extLst>");
        }
        x.raw("</p:sld>");
        String name = "ppt/slides/slide" + n + ".xml";
        if (commentRel != null) {
            comments(s, n);
        }
        if (s.notes != null && !s.notes.isEmpty()) {
            rels.add(rel("notesSlide"), "../notesSlides/notesSlide" + n + ".xml", false);
        }
        part(name, CT_PML + "slide+xml", b, x);
        put(relsName(name), rels.toBytes());
        if (s.notes != null && !s.notes.isEmpty()) {
            notes(s.notes, n, marks && s.isNotesUneditedSinceRead());
        }
    }

    private void notes(List<Block> notes, int n, boolean read) throws IOException {
        rels = new Rels();
        rels.add(rel("notesMaster"), "../notesMasters/notesMaster1.xml", false);
        rels.add(rel("slide"), "../slides/slide" + n + ".xml", false);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut x = new XmlOut(b);
        x.raw(XML).raw("<p:notes").raw(NAMESPACES).raw("><p:cSld><p:spTree>");
        emptyTree(x);
        x.raw("<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Slide Image\"/><p:cNvSpPr><a:spLocks"
                + " noGrp=\"1\" noRot=\"1\" noChangeAspect=\"1\"/></p:cNvSpPr><p:nvPr>"
                + "<p:ph type=\"sldImg\"/></p:nvPr></p:nvSpPr><p:spPr><a:xfrm>"
                + "<a:off x=\"1143000\" y=\"685800\"/><a:ext cx=\"4572000\" cy=\"3429000\"/>"
                + "</a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:sp>");
        x.raw("<p:sp><p:nvSpPr><p:cNvPr id=\"3\" name=\"Notes\"/><p:cNvSpPr><a:spLocks"
                + " noGrp=\"1\"/></p:cNvSpPr><p:nvPr><p:ph type=\"body\" idx=\"1\"/></p:nvPr>"
                + "</p:nvSpPr><p:spPr><a:xfrm><a:off x=\"685800\" y=\"4343400\"/>"
                + "<a:ext cx=\"5486400\" cy=\"4114800\"/></a:xfrm><a:prstGeom prst=\"rect\">"
                + "<a:avLst/></a:prstGeom></p:spPr><p:txBody><a:bodyPr/><a:lstStyle/>");
        PptxText.paragraphs(x, notes, rels);
        x.raw("</p:txBody></p:sp></p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/>"
                + "</p:clrMapOvr>");
        if (read) {
            // notes unedited since the read: a carrying save (PackagePassthrough) puts the
            // source notes page back, with its slide number field and everything the model drops
            x.raw("<!--cn1-src notes-read-->");
        }
        x.raw("</p:notes>");
        String name = "ppt/notesSlides/notesSlide" + n + ".xml";
        part(name, CT_PML + "notesSlide+xml", b, x);
        put(relsName(name), rels.toBytes());
    }

    private static void transition(XmlOut x, Transition t) throws IOException {
        if (t != null && t.source != null) {
            // the choice of transition markups exactly as read
            x.raw(t.source);
            return;
        }
        if (t == null || Transition.DEFAULT.equals(t)) {
            return;
        }
        String spd = t.duration <= 500 ? "fast" : t.duration <= 750 ? "med" : "slow";
        if (Transition.MAGIC_MOVE.equals(t.type)) {
            morph(x, t, spd);
            return;
        }
        for (int k = 0; k < Transition.PPTX_KINDS.length; k++) {
            if (Transition.PPTX_KINDS[k][0].equals(t.type)) {
                extended(x, t, spd, Transition.PPTX_KINDS[k]);
                return;
            }
        }
        x.raw("<p:transition").attr("spd", spd).attr("advClick", t.advanceOnClick ? null : "0")
                .attr("advTm", t.advanceAfter >= 0 ? String.valueOf(t.advanceAfter) : null)
                .raw(">");
        String dir = direction(t.direction);
        if (Transition.FADE.equals(t.type)) {
            x.raw("<p:fade/>");
        } else if (Transition.PUSH.equals(t.type)) {
            x.raw("<p:push").attr("dir", dir).raw("/>");
        } else if (Transition.COVER.equals(t.type)) {
            x.raw("<p:cover").attr("dir", dir).raw("/>");
        } else if (Transition.UNCOVER.equals(t.type)) {
            x.raw("<p:pull").attr("dir", dir).raw("/>");
        } else if (Transition.WIPE.equals(t.type)) {
            x.raw("<p:wipe").attr("dir", dir).raw("/>");
        } else if (Transition.ZOOM.equals(t.type)) {
            x.raw("<p:zoom/>");
        }
        x.raw("</p:transition>");
    }

    /// Magic Move as PowerPoint's Morph, which only PowerPoint 2016 and later know: a choice
    /// that requires the p159 namespace, falling back to a fade of the same length for any
    /// reader without it.
    private static void morph(XmlOut x, Transition t, String spd) throws IOException {
        String adv = t.advanceAfter >= 0 ? String.valueOf(t.advanceAfter) : null;
        String click = t.advanceOnClick ? null : "0";
        x.raw("<mc:AlternateContent xmlns:mc=\"http://schemas.openxmlformats.org/"
                + "markup-compatibility/2006\"><mc:Choice xmlns:p159=\"http://schemas.microsoft."
                + "com/office/powerpoint/2015/09/main\" Requires=\"p159\">");
        x.raw("<p:transition xmlns:p14=\"http://schemas.microsoft.com/office/powerpoint/2010/"
                + "main\"").attr("spd", spd).attr("p14:dur", String.valueOf(t.duration))
                .attr("advClick", click).attr("advTm", adv).raw(">");
        x.raw("<p159:morph option=\"byObject\"/></p:transition></mc:Choice><mc:Fallback>");
        x.raw("<p:transition").attr("spd", spd).attr("advClick", click).attr("advTm", adv)
                .raw("><p:fade/></p:transition></mc:Fallback></mc:AlternateContent>");
    }

    /// An effect of [Transition#PPTX_KINDS]: one in the base namespace written plainly, a
    /// newer one as a choice that requires its namespace, falling back to a fade.
    private static void extended(XmlOut x, Transition t, String spd, String[] kind)
            throws IOException {
        String adv = t.advanceAfter >= 0 ? String.valueOf(t.advanceAfter) : null;
        String click = t.advanceOnClick ? null : "0";
        String dir = Transition.isDirectional(t.type) ? direction(t.direction) : null;
        if (Transition.FLIP.equals(t.type) || Transition.CUBE.equals(t.type)) {
            // these PowerPoint effects only turn left or right
            dir = "u".equals(dir) || "l".equals(dir) ? "l" : "r";
        }
        if ("p".equals(kind[1])) {
            x.raw("<p:transition").attr("spd", spd).attr("advClick", click).attr("advTm", adv)
                    .raw("><p:" + kind[2]).attr("dir", dir).raw("/></p:transition>");
            return;
        }
        String ns = "p14".equals(kind[1]) ? "http://schemas.microsoft.com/office/powerpoint/2010/main"
                : "http://schemas.microsoft.com/office/powerpoint/2012/main";
        x.raw("<mc:AlternateContent xmlns:mc=\"http://schemas.openxmlformats.org/"
                + "markup-compatibility/2006\"><mc:Choice xmlns:" + kind[1] + "=\"" + ns
                + "\" Requires=\"" + kind[1] + "\">");
        x.raw("<p:transition xmlns:p14=\"http://schemas.microsoft.com/office/powerpoint/2010/"
                + "main\"").attr("spd", spd).attr("p14:dur", String.valueOf(t.duration))
                .attr("advClick", click).attr("advTm", adv).raw(">");
        x.raw("<" + kind[1] + ":" + kind[2]).attr("prst", kind[3]).attr("dir", dir)
                .raw("/></p:transition></mc:Choice><mc:Fallback>");
        x.raw("<p:transition").attr("spd", spd).attr("advClick", click).attr("advTm", adv)
                .raw("><p:fade/></p:transition></mc:Fallback></mc:AlternateContent>");
    }

    /// The way the incoming slide moves, from the side it enters from.
    private static String direction(String from) {
        if (Transition.FROM_LEFT.equals(from)) {
            return "r";
        }
        if (Transition.FROM_TOP.equals(from)) {
            return "d";
        }
        return Transition.FROM_BOTTOM.equals(from) ? "u" : "l";
    }

    /// Records in [#sourceIds] the source shape id of each element read with one (`e<n>`),
    /// the first claimant of an id keeping it; 1 is the shape tree's own.
    private void keepSourceIds(List<SlideElement> elements, boolean inherited) {
        for (SlideElement e : elements) {
            String id = e.id;
            if (e.inherited == inherited && id != null && id.length() > 1 && id.length() < 10 && id.charAt(0) == 'e') {
                boolean digits = true;
                for (int i = 1; i < id.length(); i++) {
                    char c = id.charAt(i);
                    digits &= c >= '0' && c <= '9';
                }
                if (digits) {
                    Integer n = Integer.valueOf(Integer.parseInt(id.substring(1)));
                    if (n.intValue() > 1 && keptIds.add(n)) {
                        sourceIds.put(id, n);
                    }
                }
            }
            if (e instanceof GroupElement) {
                keepSourceIds(((GroupElement) e).children, inherited);
            }
        }
    }

    private int register(SlideElement e, boolean text) {
        Integer kept = e.id == null ? null : sourceIds.get(e.id);
        int id;
        if (kept != null) {
            id = kept.intValue();
        } else {
            while (keptIds.contains(Integer.valueOf(nextShape))) {
                nextShape++;
            }
            id = nextShape++;
        }
        if (e.id != null) {
            shapeIds.put(e.id, Integer.valueOf(id));
            if (text) {
                textShapes.put(e.id, Boolean.TRUE);
            }
        }
        return id;
    }

    /// The adjust guides of the presets whose names do not follow the adj / adj1..adjN
    /// pattern, in the order of ECMA-376's presetShapeDefinitions.xml. PowerPoint matches a
    /// guide by name, so a wrong name is silently ignored and the shape takes its default.
    private static final String[][] GUIDE_NAMES = {
        {"star5", "adj", "hf", "vf"},
        {"star6", "adj", "hf"},
        {"hexagon", "adj", "vf"},
        {"pentagon", "hf", "vf"},
        {"bentConnector3", "adj1"},
        {"curvedConnector3", "adj1"},
    };

    static String guideName(String geometry, int i, int count) {
        for (String[] g : GUIDE_NAMES) {
            if (g[0].equals(geometry)) {
                return i + 1 < g.length ? g[i + 1] : "adj" + (i + 1);
            }
        }
        return count == 1 ? "adj" : "adj" + (i + 1);
    }

    private void nv(XmlOut x, int id, SlideElement e, String kind) throws IOException {
        String name = e.name != null && e.name.length() > 0 ? e.name
                : kind + " " + (id - 1);
        // a picture's description is its alt text
        String descr = e instanceof PictureElement ? ((PictureElement) e).picture.description
                : null;
        x.raw("<p:cNvPr").attr("id", id).attr("name", name).attr("descr", descr);
        String link = e.getLink();
        String rid = null;
        String action = null;
        if (link != null && link.startsWith("#")) {
            // a jump to a slide of the deck by its id; one to a slide no longer there is dropped
            Integer to = rels.slides == null ? null : rels.slides.get(link.substring(1));
            if (to != null) {
                rid = rels.add(NS_R + "/slide", "slide" + to + ".xml", false);
                action = "ppaction://hlinksldjump";
            }
        } else if (link != null) {
            rid = rels.add(REL_HYPERLINK, link, true);
        }
        if (rid == null && e instanceof PictureElement && ((PictureElement) e).media != null) {
            // PowerPoint's click-to-play on a clip: a click on the frame starts it
            x.raw("><a:hlinkClick r:id=\"\" action=\"ppaction://media\"/></p:cNvPr>");
        } else if (rid == null) {
            x.raw("/>");
        } else {
            x.raw("><a:hlinkClick").attr("r:id", rid).attr("action", action)
                    .raw("/></p:cNvPr>");
        }
    }

    private static void xfrm(XmlOut x, String tag, SlideElement e, boolean group)
            throws IOException {
        x.raw("<").raw(tag);
        if (e.rotation != 0) {
            x.attr("rot", String.valueOf(Math.round((double) e.rotation * 60000)));
        }
        x.attr("flipH", e.flipH ? "1" : null).attr("flipV", e.flipV ? "1" : null)
                .raw("><a:off").attr("x", emu(e.x)).attr("y", emu(e.y)).raw("/><a:ext")
                .attr("cx", emu(Math.max(0, e.width))).attr("cy", emu(Math.max(0, e.height)))
                .raw("/>");
        if (group) {
            x.raw("<a:chOff").attr("x", emu(e.x)).attr("y", emu(e.y)).raw("/><a:chExt")
                    .attr("cx", emu(Math.max(0, e.width))).attr("cy", emu(Math.max(0, e.height)))
                    .raw("/>");
        }
        x.raw("</").raw(tag).raw(">");
    }

    private void element(XmlOut x, SlideElement in) throws IOException {
        // ODF markup PPTX cannot hold: the line or box it stands for
        SlideElement e = in instanceof KeptMarkupElement ? ((KeptMarkupElement) in).getFallback() : in;
        if (!(e instanceof ShapeElement)) {
            String src = verbatim(e);
            if (src != null) {
                // the element exactly as read: table styles, row and column ids, style
                // references, choices of markup and extensions the model does not hold
                int id = register(e, false);
                if (e instanceof GroupElement) {
                    registerChildren(((GroupElement) e).children);
                    x.raw(withFirstShapeId(src, id));
                } else {
                    x.raw(withShapeId(src, id));
                }
                return;
            }
        }
        String mark = marks ? sourceMark(e) : null;
        if (mark != null) {
            // written from the model, which a save over the source package replaces with the
            // markup as read once it can point that markup's references at the saved parts
            x.raw(mark);
            modelElement(x, e);
            x.raw("<!--/cn1-src-->");
            return;
        }
        modelElement(x, e);
    }

    /// The comment opening the model markup of an unedited element whose source markup this
    /// writer cannot use by itself, or null: the place and name of that markup in the source
    /// shape tree, for PackagePassthrough.
    private static String sourceMark(SlideElement e) {
        String src = e.inherited ? null : e.source;
        if (src == null || e.sourceAt < 0 || src.length() < 2 || src.charAt(0) != '<') {
            return null;
        }
        int end = 1;
        while (end < src.length() && src.charAt(end) > ' ' && src.charAt(end) != '>'
                && src.charAt(end) != '/') {
            end++;
        }
        String name = src.substring(1, end);
        int colon = name.indexOf(':');
        return "<!--cn1-src " + e.sourceAt + " " + name.substring(colon + 1) + "-->";
    }

    private void modelElement(XmlOut x, SlideElement e) throws IOException {
        if (e instanceof ShapeElement) {
            shape(x, (ShapeElement) e);
        } else if (e instanceof PictureElement) {
            pictureElement(x, (PictureElement) e);
        } else if (e instanceof EmbeddedPartElement) {
            PictureElement pe = ((EmbeddedPartElement) e).toPictureElement();
            if (pe != null) {
                pictureElement(x, pe);
            }
        } else if (e instanceof TableElement) {
            table(x, (TableElement) e);
        } else if (e instanceof ChartElement) {
            chart(x, (ChartElement) e);
        } else if (e instanceof DiagramElement) {
            group(x, ((DiagramElement) e).toGroup(), e);
        } else if (e instanceof GroupElement) {
            group(x, (GroupElement) e, e);
        }
    }

    private void group(XmlOut x, GroupElement g, SlideElement original) throws IOException {
        int id = register(original, false);
        x.raw("<p:grpSp><p:nvGrpSpPr>");
        nv(x, id, original, "Group");
        x.raw(original.isLocked() ? "<p:cNvGrpSpPr><a:grpSpLocks noGrp=\"1\" noUngrp=\"1\""
                + " noMove=\"1\" noResize=\"1\" noRot=\"1\"/></p:cNvGrpSpPr>" : "<p:cNvGrpSpPr/>");
        x.raw("<p:nvPr/></p:nvGrpSpPr><p:grpSpPr>");
        xfrm(x, "a:xfrm", g, true);
        x.raw("</p:grpSpPr>");
        for (SlideElement c : g.children) {
            element(x, c);
        }
        x.raw("</p:grpSp>");
    }

    private void shape(XmlOut x, ShapeElement s) throws IOException {
        int id = register(s, s.text != null);
        String src = s.inherited ? null : s.source;
        if (src != null && src.indexOf(":ph ") < 0 && src.indexOf(":ph/") < 0
                && !refersToParts(src)) {
            // the shape exactly as read: theme style references, text body settings and
            // non-visual extras the model does not hold stay as they were
            x.raw(withShapeId(src, id));
            return;
        }
        x.raw("<p:sp><p:nvSpPr>");
        nv(x, id, s, s.placeholder != null ? "Placeholder" : "Shape");
        // the source's own locks and placeholder reference, when the element was not edited:
        // neither depends on anything the model holds
        String locks = src == null ? null : plainChild(src, "p:cNvSpPr");
        String nvPr = src == null ? null : plainChild(src, "p:nvPr");
        if (locks != null) {
            x.raw(locks);
        } else {
            // a lock is PowerPoint's: no moving, resizing, rotating or grouping it
            x.raw(s.isLocked() ? "<p:cNvSpPr><a:spLocks noGrp=\"1\" noMove=\"1\" noResize=\"1\""
                    + " noRot=\"1\"/></p:cNvSpPr>" : "<p:cNvSpPr/>");
        }
        if (nvPr != null) {
            x.raw(nvPr);
        } else {
            x.raw("<p:nvPr>");
            if (s.placeholder != null && s.placeholder.length() > 0) {
                x.raw("<p:ph").attr("type", s.placeholder)
                        .attr("idx", ShapeElement.TITLE.equals(s.placeholder) ? null : "1").raw("/>");
            }
            x.raw("</p:nvPr>");
        }
        x.raw("</p:nvSpPr><p:spPr>");
        xfrm(x, "a:xfrm", s, false);
        CustomGeometry custom = s.getCustomGeometry();
        if (custom != null) {
            // a freeform: the file's own element, guides and handles included, while the
            // geometry is unedited; otherwise the paths the model holds
            String carried = s.getCustomGeometrySource();
            x.raw(carried != null ? carried : custom.toDrawingML());
        } else {
            String geometry = s.geometry == null || s.geometry.length() == 0 ? "rect" : s.geometry;
            x.raw("<a:prstGeom").attr("prst", geometry).raw("><a:avLst>");
            int n = s.adjustCount();
            for (int i = 0; i < n; i++) {
                x.raw("<a:gd").attr("name", guideName(geometry, i, n))
                        .attr("fmla", "val " + pct(s.adjust(i, 0))).raw("/>");
            }
            x.raw("</a:avLst></a:prstGeom>");
        }
        if (s.isLine()) {
            x.raw("<a:noFill/>");
        } else {
            // PowerPoint has no opacity for a whole shape; its fill carries it
            Fill f = s.fill;
            fill(x, f != null && s.getOpacity() < 1 ? f.withAlpha(f.alpha * s.getOpacity()) : f);
        }
        line(x, s.line);
        if (s.isShadow()) {
            Shadow sh = s.getShadow();
            x.raw("<a:effectLst><a:outerShdw blurRad=\"" + Math.round(sh.blur * 12700.0)
                    + "\" dist=\"" + Math.round(sh.distance * 12700.0) + "\" dir=\""
                    + Math.round(sh.angle * 60000.0) + "\" algn=\"tl\" rotWithShape=\"0\">"
                    + "<a:srgbClr val=\"" + hex(sh.color) + "\"><a:alpha val=\""
                    + Math.round(sh.opacity * 100000.0) + "\"/></a:srgbClr></a:outerShdw></a:effectLst>");
        }
        x.raw("</p:spPr>");
        if (s.getStyleSource() != null) {
            // the theme references as read; the properties above override what they cover
            x.raw(s.getStyleSource());
        }
        if (s.text != null) {
            PptxText.body(x, "p:txBody", s.text, rels);
        }
        x.raw("</p:sp>");
    }

    /// Whether a shape's source refers to another part through a relationship id, which the
    /// writer numbers afresh.
    private void registerChildren(List<SlideElement> children) {
        for (SlideElement c : children) {
            register(c, c instanceof ShapeElement && ((ShapeElement) c).text != null);
            if (c instanceof GroupElement) {
                registerChildren(((GroupElement) c).children);
            }
        }
    }

    /// The markup `e` was read from, ready to stand in the slide, or null when the element
    /// is written from the model: it was edited (an edit drops the source), taken from the
    /// layout, stands on a placeholder, or refers to a part this save cannot point at again.
    /// A picture's one image reference is pointed at the image this save writes for it.
    private String verbatim(SlideElement e) throws IOException {
        String src = e.inherited ? null : e.source;
        if (src == null || src.indexOf(":ph ") >= 0 || src.indexOf(":ph/") >= 0
                || e instanceof EmbeddedPartElement || e instanceof DiagramElement
                || e instanceof ChartElement) {
            return null;
        }
        if (!refersToParts(src)) {
            return src;
        }
        if (!(e instanceof PictureElement)) {
            return null;
        }
        PictureElement p = (PictureElement) e;
        if (p.picture == null || p.picture.isLinked() || p.media != null) {
            return null;
        }
        String prefix = relPrefix(src);
        if (prefix == null) {
            return null;
        }
        String key = " " + prefix + ":embed=\"";
        String old = null;
        String mark = " " + prefix + ":";
        for (int at = src.indexOf(mark); at >= 0; at = src.indexOf(mark, at + 1)) {
            if (!src.startsWith(key, at)) {
                return null;
            }
            int end = src.indexOf('"', at + key.length());
            if (end < 0) {
                return null;
            }
            String id = src.substring(at + key.length(), end);
            if (old != null && !old.equals(id)) {
                return null;
            }
            old = id;
        }
        if (old == null) {
            return null;
        }
        String from = key + old + "\"";
        String to = key + picture(p.picture) + "\"";
        StringBuilder b = new StringBuilder(src.length() + 8);
        int last = 0;
        for (int at = src.indexOf(from); at >= 0; at = src.indexOf(from, last)) {
            b.append(src.substring(last, at)).append(to);
            last = at + from.length();
        }
        return b.append(src.substring(last)).toString();
    }

    /// The prefix `xml` declares for the relationships namespace, or null.
    static String relPrefix(String xml) {
        int at = xml.indexOf("\"" + NS_R + "\"");
        if (at < 0) {
            return null;
        }
        int eq = xml.lastIndexOf('=', at);
        int colon = eq < 0 ? -1 : xml.lastIndexOf(':', eq);
        if (colon < 5 || !xml.startsWith("xmlns", colon - 5)) {
            return null;
        }
        return xml.substring(colon + 1, eq);
    }

    /// `xml` with the id of its first `cNvPr` alone set to `id`: a group's members keep
    /// theirs.
    static String withFirstShapeId(String xml, int id) {
        int nv = xml.indexOf("cNvPr ");
        int end = nv < 0 ? -1 : xml.indexOf('>', nv);
        int at = nv < 0 ? -1 : xml.indexOf(" id=\"", nv);
        if (end < 0 || at < 0 || at > end) {
            return xml;
        }
        int close = xml.indexOf('"', at + 5);
        return xml.substring(0, at + 5) + id + xml.substring(close);
    }

    static boolean refersToParts(String xml) {
        int at = xml.indexOf("\"" + NS_R + "\"");
        if (at < 0) {
            return false;
        }
        int eq = xml.lastIndexOf('=', at);
        int colon = xml.lastIndexOf(':', eq);
        if (eq < 0 || colon < 0 || colon > eq) {
            return true;
        }
        String prefix = xml.substring(colon + 1, eq);
        return xml.indexOf(" " + prefix + ":") >= 0;
    }

    /// `xml` with the id of its first `cNvPr` set to `id`.
    static String withShapeId(String xml, int id) {
        // every cNvPr: a shape inside AlternateContent has one in each branch
        String out = xml;
        int from = 0;
        while (true) {
            int nv = out.indexOf("cNvPr ", from);
            if (nv < 0) {
                return out;
            }
            int end = out.indexOf('>', nv);
            int at = out.indexOf(" id=\"", nv);
            if (end < 0) {
                return out;
            }
            if (at >= 0 && at < end) {
                int close = out.indexOf('"', at + 5);
                out = out.substring(0, at + 5) + id + out.substring(close);
            }
            from = nv + 6;
        }
    }

    /// The child `qname` of a source shape when it uses no prefix but `p` and `a` and refers
    /// to no part, so it can stand in the writer's own element; null otherwise.
    static String plainChild(String xml, String qname) {
        String c = RawXml.element(xml, qname);
        if (c == null || c.indexOf("xmlns") >= 0 || refersToParts(xml) && c.indexOf("r:") >= 0) {
            return null;
        }
        for (int i = c.indexOf(':'); i >= 0; i = c.indexOf(':', i + 1)) {
            int k = i - 1;
            while (k >= 0 && (Character.isLetterOrDigit(c.charAt(k)))) {
                k--;
            }
            String prefix = c.substring(k + 1, i);
            if (k >= 0 && (c.charAt(k) == '<' || c.charAt(k) == '/' || c.charAt(k) == ' ')
                    && !"p".equals(prefix) && !"a".equals(prefix)) {
                return null;
            }
        }
        return c;
    }

    private void pictureElement(XmlOut x, PictureElement p) throws IOException {
        int id = register(p, false);
        x.raw("<p:pic><p:nvPicPr>");
        nv(x, id, p, "Picture");
        x.raw(p.isLocked() ? "<p:cNvPicPr><a:picLocks noGrp=\"1\" noMove=\"1\" noResize=\"1\""
                + " noRot=\"1\" noChangeAspect=\"1\"/></p:cNvPicPr>"
                : "<p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr>");
        if (p.media == null) {
            x.raw("<p:nvPr/>");
        } else {
            // the clip is both a video (or audio) link and, for PowerPoint 2010 on, embedded media
            PictureElement.ClipSource src = p.getClipSource();
            String own = src == null || src.path == null ? null : OdpWriter.extensionOfPath(src.path);
            String clip = clip(p.media, own);
            boolean audio = p.media.mimeType != null && p.media.mimeType.startsWith("audio/")
                    || "wav".equals(own) || "mp3".equals(own) || "m4a".equals(own) || "wma".equals(own)
                    || "ogg".equals(own) || "aif".equals(own) || "aiff".equals(own);
            String link = rels.add(rel(audio ? "audio" : "video"), clip, false);
            String embed = rels.add(MEDIA_REL, clip, false);
            x.raw("<p:nvPr><a:").raw(audio ? "audioFile" : "videoFile").attr("r:link", link)
                    .raw("/><p:extLst><p:ext uri=\"{DAA4B4D4-6D71-4841-9C94-3DA8B5FE2B6C}\">"
                    + "<p14:media xmlns:p14=\"http://schemas.microsoft.com/office/powerpoint/2010/main\"")
                    .attr("r:embed", embed).raw("/></p:ext></p:extLst></p:nvPr>");
        }
        x.raw("</p:nvPicPr><p:blipFill>");
        blip(x, p.picture, p.getOpacity());
        if (p.isCropped()) {
            x.raw("<a:srcRect").attr("l", pct(p.cropLeft)).attr("t", pct(p.cropTop))
                    .attr("r", pct(p.cropRight)).attr("b", pct(p.cropBottom)).raw("/>");
        }
        x.raw("<a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr>");
        xfrm(x, "a:xfrm", p, false);
        x.raw("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>");
        line(x, p.line);
        x.raw("</p:spPr></p:pic>");
    }

    private void blip(XmlOut x, Picture p) throws IOException {
        if (p == null) {
            x.raw("<a:blip/>");
            return;
        }
        String r = picture(p);
        x.raw("<a:blip").attr(p.isLinked() ? "r:link" : "r:embed", r).raw("/>");
    }

    // a picture fill's blip, its opacity below 1 written as the blip's alphaModFix
    private void blip(XmlOut x, Picture p, float alpha) throws IOException {
        if (p == null || alpha >= 1) {
            blip(x, p);
            return;
        }
        String r = picture(p);
        x.raw("<a:blip").attr(p.isLinked() ? "r:link" : "r:embed", r).raw("><a:alphaModFix")
                .attr("amt", String.valueOf(Math.round((double) Math.max(0, alpha) * 100000)))
                .raw("/></a:blip>");
    }

    private static void color(XmlOut x, int rgb, float alpha) throws IOException {
        x.raw("<a:srgbClr").attr("val", hex(rgb));
        if (alpha < 1) {
            x.raw("><a:alpha").attr("val", pct(Math.max(0, alpha))).raw("/></a:srgbClr>");
        } else {
            x.raw("/>");
        }
    }

    private void fill(XmlOut x, Fill f) throws IOException {
        if (f == null || f.kind == Fill.NONE) {
            x.raw("<a:noFill/>");
        } else if (f.kind == Fill.SOLID) {
            x.raw("<a:solidFill>");
            if (f.getColorSource() != null) {
                // the theme color and modifiers as read, which the theme resolves again
                x.raw(f.getColorSource());
            } else {
                color(x, f.color, f.alpha);
            }
            x.raw("</a:solidFill>");
        } else if (f.kind == Fill.GRADIENT && f.getGradientSource() != null) {
            // every stop and its theme color as read, which the theme resolves again
            x.raw("<a:gradFill rotWithShape=\"1\">");
            x.raw(f.getGradientSource());
            x.raw("</a:gradFill>");
        } else if (f.kind == Fill.GRADIENT) {
            x.raw("<a:gradFill rotWithShape=\"1\"><a:gsLst>");
            float[] pos = f.getStopPositions();
            int[] cols = f.getStopColors();
            for (int i = 0; i < pos.length; i++) {
                x.raw("<a:gs").attr("pos", String.valueOf(Math.round(pos[i] * 100000.0)))
                        .raw(">");
                color(x, cols[i], f.alpha);
                x.raw("</a:gs>");
            }
            x.raw("</a:gsLst>");
            if (f.isRadial()) {
                x.raw("<a:path path=\"circle\"><a:fillToRect l=\"50000\" t=\"50000\""
                        + " r=\"50000\" b=\"50000\"/></a:path></a:gradFill>");
            } else {
                float a = f.angle % 360;
                if (a < 0) {
                    a += 360;
                }
                x.raw("<a:lin").attr("ang", String.valueOf(Math.round((double) a * 60000)))
                        .attr("scaled", "0").raw("/></a:gradFill>");
            }
        } else {
            x.raw("<a:blipFill rotWithShape=\"1\">");
            blip(x, f.picture, f.alpha);
            float[] t = f.getTile();
            if (t == null) {
                x.raw("<a:stretch><a:fillRect/></a:stretch></a:blipFill>");
            } else {
                String flip = t[4] > 0 ? t[5] > 0 ? "xy" : "x" : t[5] > 0 ? "y" : "none";
                x.raw("<a:tile").attr("tx", String.valueOf(Math.round((double) t[2] * 12700)))
                        .attr("ty", String.valueOf(Math.round((double) t[3] * 12700)))
                        .attr("sx", String.valueOf(Math.round((double) t[0] * 100000)))
                        .attr("sy", String.valueOf(Math.round((double) t[1] * 100000)))
                        .attr("flip", flip).attr("algn", f.tileAlign).raw("/></a:blipFill>");
            }
        }
    }

    private static String arrow(String a) {
        if (LineStyle.ARROW_TRIANGLE.equals(a) || LineStyle.ARROW_OPEN.equals(a)
                || LineStyle.ARROW_OVAL.equals(a)) {
            return a;
        }
        return null;
    }

    private static void line(XmlOut x, LineStyle l) throws IOException {
        if (l == null || !l.isVisible()) {
            if (l == null || l.width <= 0 && l.getJoin() == null && !l.hasEnds()) {
                x.raw("<a:ln><a:noFill/></a:ln>");
                return;
            }
            x.raw("<a:ln");
            if (l.width > 0) {
                x.attr("w", emu(l.width));
            }
            x.raw("><a:noFill/>");
            joinAndEnds(x, l);
            x.raw("</a:ln>");
            return;
        }
        x.raw("<a:ln").attr("w", emu(l.width)).raw("><a:solidFill>");
        if (l.getColorSource() != null) {
            // the theme color and modifiers as read, which the theme resolves again
            x.raw(l.getColorSource());
        } else {
            color(x, l.color, l.alpha);
        }
        x.raw("</a:solidFill>");
        if (LineStyle.DASH.equals(l.dash)) {
            x.raw("<a:prstDash val=\"dash\"/>");
        } else if (LineStyle.DOT.equals(l.dash)) {
            x.raw("<a:prstDash val=\"sysDot\"/>");
        } else {
            x.raw("<a:prstDash val=\"solid\"/>");
        }
        joinAndEnds(x, l);
        x.raw("</a:ln>");
    }

    // the corner join and the line ends of `l`, in the schema's order
    private static void joinAndEnds(XmlOut x, LineStyle l) throws IOException {
        if (LineStyle.JOIN_ROUND.equals(l.getJoin())) {
            x.raw("<a:round/>");
        } else if (LineStyle.JOIN_BEVEL.equals(l.getJoin())) {
            x.raw("<a:bevel/>");
        } else if (LineStyle.JOIN_MITER.equals(l.getJoin())) {
            x.raw("<a:miter");
            if (l.getMiterLimit() > 0) {
                x.attr("lim", String.valueOf(Math.round(l.getMiterLimit() * 100000)));
            }
            x.raw("/>");
        }
        lineEnd(x, "headEnd", arrow(l.head), l.hasEnds(), l.getHeadWidth(), l.getHeadLength());
        lineEnd(x, "tailEnd", arrow(l.tail), l.hasEnds(), l.getTailWidth(), l.getTailLength());
    }

    private static void lineEnd(XmlOut x, String tag, String type, boolean stated, String w,
            String len) throws IOException {
        if (type == null && !stated) {
            return;
        }
        x.raw("<a:" + tag);
        if (type != null) {
            x.attr("type", type);
        } else if (w != null || len != null) {
            x.attr("type", "none");
        }
        if (w != null) {
            x.attr("w", w);
        }
        if (len != null) {
            x.attr("len", len);
        }
        x.raw("/>");
    }

    private void frameStart(XmlOut x, SlideElement e, String kind, String uri)
            throws IOException {
        frameStart(x, e, kind, uri, register(e, false));
    }

    private void frameStart(XmlOut x, SlideElement e, String kind, String uri, int id)
            throws IOException {
        x.raw("<p:graphicFrame><p:nvGraphicFramePr>");
        nv(x, id, e, kind);
        x.raw("<p:cNvGraphicFramePr><a:graphicFrameLocks noGrp=\"1\"/></p:cNvGraphicFramePr>"
                + "<p:nvPr/></p:nvGraphicFramePr>");
        xfrm(x, "p:xfrm", e, false);
        x.raw("<a:graphic><a:graphicData").attr("uri", uri).raw(">");
    }

    private void chart(XmlOut x, ChartElement c) throws IOException {
        charts++;
        String name = "charts/chart" + charts + ".xml";
        String r = rels.add(rel("chart"), "../" + name, false);
        String c1 = "http://schemas.openxmlformats.org/drawingml/2006/chart";
        if (ChartElement.HISTOGRAM.equals(c.kind)) {
            // PowerPoint draws a histogram from a chartex part; anything older takes the
            // c:chart columns of the fallback, which carries the same samples
            String exName = "charts/chartEx" + charts + ".xml";
            String rx = rels.add(PptxChart.CHARTEX_REL, "../" + exName, false);
            int id = register(c, false);
            x.raw("<mc:AlternateContent xmlns:mc=\"http://schemas.openxmlformats.org/"
                    + "markup-compatibility/2006\"><mc:Choice xmlns:cx1=\"").raw(PptxChart.CX1_NS)
                    .raw("\" Requires=\"cx1\">");
            frameStart(x, c, "Chart", PptxChart.CX_NS, id);
            x.raw("<cx:chart xmlns:cx=\"").raw(PptxChart.CX_NS).raw("\"").attr("r:id", rx)
                    .raw("/></a:graphicData></a:graphic></p:graphicFrame></mc:Choice><mc:Fallback>");
            frameStart(x, c, "Chart", c1, id);
            x.raw("<c:chart xmlns:c=\"").raw(c1).raw("\"").attr("r:id", r)
                    .raw("/></a:graphicData></a:graphic></p:graphicFrame></mc:Fallback>"
                    + "</mc:AlternateContent>");
            ByteArrayOutputStream bx = new ByteArrayOutputStream();
            XmlOut xx = new XmlOut(bx);
            PptxChart.writeHistogram(xx, c);
            part("ppt/" + exName, PptxChart.CHARTEX_TYPE, bx, xx);
        } else {
            frameStart(x, c, "Chart", c1);
            x.raw("<c:chart xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\"")
                .attr("r:id", r).raw("/></a:graphicData></a:graphic></p:graphicFrame>");
        }
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        XmlOut cx = new XmlOut(b);
        PptxChart.write(cx, c);
        part("ppt/" + name, CT + "drawingml.chart+xml", b, cx);
    }

    private void table(XmlOut x, TableElement te) throws IOException {
        Table t = te.table;
        int rows = Math.max(1, t.rows());
        int cols = Math.max(1, t.columns());
        frameStart(x, te, "Table", "http://schemas.openxmlformats.org/drawingml/2006/table");
        x.raw("<a:tbl><a:tblPr").attr("firstRow", t.headerRows > 0 ? "1" : null)
                .raw("/><a:tblGrid>");
        List<Float> widths = t.columnWidths();
        float total = 0;
        if (widths.size() == cols) {
            for (Float w : widths) {
                total += w.floatValue();
            }
        }
        for (int c = 0; c < cols; c++) {
            float w = total > 0 ? te.width * widths.get(c).floatValue() / total : te.width / cols;
            x.raw("<a:gridCol").attr("w", emu(w)).raw("/>");
        }
        x.raw("</a:tblGrid>");
        String rowH = emu(te.height / rows);
        for (int r = 0; r < rows; r++) {
            x.raw("<a:tr").attr("h", rowH).raw(">");
            for (int c = 0; c < cols; c++) {
                cell(x, t, r, c);
            }
            x.raw("</a:tr>");
        }
        x.raw("</a:tbl></a:graphicData></a:graphic></p:graphicFrame>");
    }

    private void cell(XmlOut x, Table t, int r, int c) throws IOException {
        x.raw("<a:tc");
        boolean covered = r < t.rows() && c < t.columns() && t.covered(r, c);
        if (covered) {
            for (Table.Merge m : t.merges) {
                if (m.contains(r, c)) {
                    x.attr("hMerge", c > m.column ? "1" : null)
                            .attr("vMerge", r > m.row ? "1" : null);
                    break;
                }
            }
        } else if (r < t.rows() && c < t.columns()) {
            Table.Merge m = t.span(r, c);
            if (m != null) {
                x.attr("gridSpan", m.columns > 1 ? String.valueOf(m.columns) : null)
                        .attr("rowSpan", m.rows > 1 ? String.valueOf(m.rows) : null);
            }
        }
        x.raw("><a:txBody><a:bodyPr/><a:lstStyle/>");
        List<Block> blocks = r < t.rows() && c < t.columns() ? t.cell(r, c) : null;
        PptxText.paragraphs(x, covered ? null : blocks, rels);
        x.raw("</a:txBody><a:tcPr>");
        String border = "<a:solidFill><a:srgbClr val=\"808080\"/></a:solidFill>";
        String[] sides = {"a:lnL", "a:lnR", "a:lnT", "a:lnB"};
        for (String side : sides) {
            x.raw("<").raw(side).raw(" w=\"12700\">").raw(border).raw("</").raw(side).raw(">");
        }
        if (r < t.headerRows) {
            x.raw("<a:solidFill><a:srgbClr val=\"E7ECF2\"/></a:solidFill>");
        }
        x.raw("</a:tcPr></a:tc>");
    }
}
