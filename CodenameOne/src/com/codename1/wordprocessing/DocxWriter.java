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
import com.codename1.impl.office.RawXml;
import com.codename1.ui.geom.PathIterator;
import com.codename1.util.StringUtil;
import com.codename1.io.zip.ZipArchiveOutputStream;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;

/// Writes a document as Office Open XML (`.docx`).
///
/// Every run carries its complete formatting, so the file looks the same in any reader whatever
/// its defaults. Embedded components are written as their snapshot picture; a component with no
/// snapshot is left out.
final class DocxWriter {
    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String R =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String REL = R + "/";
    private static final String NS = " xmlns:w=\"" + W + "\" xmlns:r=\"" + R + "\""
            + " xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\""
            + " xmlns:wps=\"http://schemas.microsoft.com/office/word/2010/wordprocessingShape\""
            + " xmlns:wpg=\"http://schemas.microsoft.com/office/word/2010/wordprocessingGroup\""
            + " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\""
            + " xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\""
            + " xmlns:m=\"" + MathXml.OMML_NS + "\"";
    static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n";

    private final Document doc;
    // Where this writer's own list ids start: past those of the numbering the document was read
    // with, which is written back beside them.
    private final int absOffset;
    // the id of the move range last opened; ranges count from far above the revision ids
    private int moveRange = 900000;
    private final int numOffset;
    private final Map<String, String> media = new LinkedHashMap<String, String>();
    private final List<byte[]> mediaData = new ArrayList<byte[]>();
    /// The relationships of the part being written; a header has its own.
    private List<String[]> rels = new ArrayList<String[]>();
    /// `{part name, root element, relationships}` of each header and footer written.
    private final List<Object[]> furniture = new ArrayList<Object[]>();
    private final List<String> sectionRefs = new ArrayList<String>();
    private final List<HeaderFooters> sectionOwn = new ArrayList<HeaderFooters>();
    private boolean evenAndOdd;
    private final StringBuilder footnotes = new StringBuilder(); //NOPMD AvoidStringBufferField - a single-use writer owns its output
    private final StringBuilder endnotes = new StringBuilder(); //NOPMD AvoidStringBufferField - a single-use writer owns its output
    private final Set<String> styleNames = new LinkedHashSet<String>();
    private final List<Integer> restarts = new ArrayList<Integer>();
    private final Map<String, Integer> commentIds = new LinkedHashMap<String, Integer>();
    private int footnoteCount;
    private int endnoteCount;
    private int drawingCount;
    private int revisionCount = 1000000;
    private final Map<String, Integer> currentNum = new HashMap<String, Integer>();
    private final List<String> formatKeys = new ArrayList<String>();

    // the paragraphs standing for sub-documents, by id, each with its link target
    private final Map<String, String> subDocs = new HashMap<String, String>();

    private DocxWriter(Document doc) {
        // a master document's sub-documents go back as Word's links, without their content
        this.doc = SubDocuments.collapse(doc, subDocs);
        this.absOffset = maxId(doc.sourceNumbering, "w:abstractNum", "w:abstractNumId") + 1;
        this.numOffset = Math.max(0, maxId(doc.sourceNumbering, "w:num", "w:numId"));
    }

    // the marks of fields whose code runs over two paragraphs that are written; see spanMarks
    private final Set<FieldMark> spanMarks = new HashSet<FieldMark>();

    /// Adds the ids of the paragraphs inside text boxes and shapes, which carry comments too.
    private static void boxIds(List<Block> blocks, List<String> out) {
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                RichText t = ((Paragraph) b).text;
                for (int i = 0; i < t.runCount(); i++) {
                    Inline o = t.runObject(i);
                    if (o instanceof Note) {
                        boxIds(((Note) o).blocks, out);
                    } else if (o instanceof Picture && ((Picture) o).shape != null
                            && ((Picture) o).shape.content() != null) {
                        List<Block> c = ((Picture) o).shape.content();
                        DocumentModel.collectIds(c, out);
                        boxIds(c, out);
                    }
                }
            } else if (b instanceof Picture && ((Picture) b).shape != null
                    && ((Picture) b).shape.content() != null) {
                List<Block> c = ((Picture) b).shape.content();
                DocumentModel.collectIds(c, out);
                boxIds(c, out);
            } else if (b instanceof Table) {
                Table t = (Table) b;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        boxIds(t.cell(r, c), out);
                    }
                }
            }
        }
    }

    static void write(Document doc, OutputStream out) throws IOException {
        new DocxWriter(doc).write(out);
    }

    private void write(OutputStream out) throws IOException {
        int n = 0;
        // a comment whose anchor paragraph is gone would be half a range, which Word rejects
        List<String> paragraphIds = new ArrayList<String>();
        DocumentModel.collectIds(doc.blocks, paragraphIds);
        boxIds(doc.blocks, paragraphIds);
        // a comment may sit in a header or footer: Word keeps its range in that part
        List<List<Block>> margins = new ArrayList<List<Block>>();
        margins.add(doc.header);
        margins.add(doc.footer);
        margins.add(doc.firstHeader);
        margins.add(doc.firstFooter);
        margins.add(doc.evenHeader);
        margins.add(doc.evenFooter);
        for (List<Block> m : margins) {
            if (m != null) {
                DocumentModel.collectIds(m, paragraphIds);
                boxIds(m, paragraphIds);
            }
        }
        Set<String> present = new HashSet<String>(paragraphIds);
        for (Comment c : doc.comments) {
            if (present.contains(c.startId) && present.contains(c.endId)) {
                commentIds.put(c.id, Integer.valueOf(n++));
            }
        }
        spanMarks(doc.blocks, spanMarks);
        headerParts();
        StringBuilder body = new StringBuilder();
        body.append(XML).append("<w:document").append(NS).append('>');
        if (doc.page.pageColor >= 0) {
            body.append("<w:background w:color=\"").append(hex6(doc.page.pageColor)).append("\"/>");
        }
        body.append("<w:body>");
        // Word keeps a section's properties at its end: in the last paragraph of each section
        // but the final one, whose properties close the body
        PageSpec page = doc.page;
        boolean continuous = false;
        int sectionIndex = 0;
        List<Block> section = new ArrayList<Block>();
        for (Block block : doc.blocks) {
            if (block instanceof SectionBreak) {
                blocks(body, section);
                section.clear();
                SectionBreak br = (SectionBreak) block;
                sectionParagraph(body, br.sectionMark, page, continuous, sectionIndex++);
                page = br.page;
                continuous = !br.newPage;
                sectionProtection = br.isProtected() ? 1 : 0;
            } else {
                section.add(block);
            }
        }
        blocks(body, section);
        sectPr(body, page, continuous, sectionIndex);
        sectionProtection = -1;
        body.append("</w:body></w:document>");
        dropUnclosedPermissions(body);

        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out);
        entry(zip, "[Content_Types].xml", contentTypes());
        entry(zip, "_rels/.rels", XML + "<Relationships xmlns=\"http://schemas.openxmlformats.org/"
                + "package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"" + REL
                + "officeDocument\" Target=\"word/document.xml\"/><Relationship Id=\"rId2\" "
                + "Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/"
                + "core-properties\" Target=\"docProps/core.xml\"/></Relationships>");
        entry(zip, "docProps/core.xml", core());
        entry(zip, "word/document.xml", body.toString());
        for (int i = 0; i < diagramParts.size(); i++) {
            byte[] d = diagramBytes.get(i);
            zip.putNextEntry(new ZipEntry(diagramParts.get(i)[0]));
            zip.write(d, 0, d.length);
            zip.closeEntry();
        }
        for (int i = 0; i < chartNames.size(); i++) {
            byte[] d = chartBytes.get(i);
            zip.putNextEntry(new ZipEntry(chartNames.get(i)));
            zip.write(d, 0, d.length);
            zip.closeEntry();
        }
        entry(zip, "word/styles.xml", styles(body));
        entry(zip, "word/numbering.xml", numbering());
        entry(zip, "word/theme/theme1.xml", keptTheme(doc.theme));
        String themeRels = doc.theme.sourceRels();
        if (themeRels != null) {
            entry(zip, "word/theme/_rels/theme1.xml.rels", themeRels);
            String[] names = doc.theme.sourcePartNames();
            for (int i = 0; i < names.length; i++) {
                byte[] d = doc.theme.sourcePartData(i);
                zip.putNextEntry(new ZipEntry(names[i]));
                zip.write(d, 0, d.length);
                zip.closeEntry();
            }
        }
        entry(zip, "word/settings.xml", XML + "<w:settings" + NS + ">"
                + (doc.trackChanges ? "<w:trackRevisions/>" : "") + protection()
                + (evenAndOdd ? "<w:evenAndOddHeaders/>"
                : doc.sourceEvenAndOddOff ? "<w:evenAndOddHeaders w:val=\"0\"/>" : "")
                + "<w:defaultTabStop w:val=\"720\"/>"
                + (doc.page.has(PageSpec.HYPHENATE) ? "<w:autoHyphenation/>" : "")
                + (doc.page.has(PageSpec.COMPRESS_PUNCTUATION)
                ? "<w:characterSpacingControl w:val=\"compressPunctuation\"/>"
                : "<w:characterSpacingControl w:val=\"doNotCompress\"/>")
                + settingsNotes()
                + "<w:compat><w:compatSetting w:name="
                + "\"compatibilityMode\" w:uri=\"http://schemas.microsoft.com/office/word\" "
                + "w:val=\"15\"/></w:compat></w:settings>");
        entry(zip, "word/footnotes.xml", notesPart("footnotes", "footnote", footnotes));
        entry(zip, "word/endnotes.xml", notesPart("endnotes", "endnote", endnotes));
        if (!commentIds.isEmpty()) {
            entry(zip, "word/comments.xml", comments());
            entry(zip, "word/commentsExtended.xml", commentsExtended());
            if (hasDurableIds()) {
                entry(zip, "word/commentsIds.xml", commentsIds());
                entry(zip, "word/commentsExtensible.xml", commentsExtensible());
            }
        }
        if (!doc.sources.isEmpty()) {
            entry(zip, "customXml/item1.xml", sources());
            entry(zip, "customXml/itemProps1.xml", XML + "<ds:datastoreItem ds:itemID=\"{6F2B6C1E-"
                    + "7D3A-4C5B-9E2F-1A0B3C4D5E6F}\" xmlns:ds=\"http://schemas.openxmlformats.org/"
                    + "officeDocument/2006/customXml\"><ds:schemaRefs><ds:schemaRef ds:uri=\""
                    + BIB + "\"/></ds:schemaRefs></ds:datastoreItem>");
            entry(zip, "customXml/_rels/item1.xml.rels", XML + "<Relationships xmlns=\"http://"
                    + "schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id="
                    + "\"rId1\" Type=\"" + REL + "customXmlProps\" Target=\"itemProps1.xml\"/>"
                    + "</Relationships>");
        }
        entry(zip, "word/_rels/document.xml.rels", documentRels());
        for (Object[] f : furniture) {
            entry(zip, "word/" + f[0], (String) f[1]);
            @SuppressWarnings("unchecked")
            List<String[]> own = (List<String[]>) f[2];
            StringBuilder r = new StringBuilder(XML);
            r.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/")
                    .append("relationships\">");
            for (String[] x : own) {
                rel(r, x[0], x[1], x[2], "1".equals(x[3]));
            }
            entry(zip, "word/_rels/" + f[0] + ".rels", r.append("</Relationships>").toString());
        }
        int i = 0;
        for (String name : media.values()) {
            byte[] data = mediaData.get(i++);
            zip.putNextEntry(new ZipEntry("word/" + name));
            zip.write(data, 0, data.length);
            zip.closeEntry();
        }
        zip.finish();
    }

    private static void entry(ZipArchiveOutputStream zip, String name, String content)
            throws IOException {
        byte[] b = StringUtil.getBytes(declareExtensions(content));
        zip.putNextEntry(new ZipEntry(name));
        zip.write(b, 0, b.length);
        zip.closeEntry();
    }

    /// Writes a `w:footnotePr` or `w:endnotePr`; `inner` is markup that goes before its rules
    /// (the separator references the settings part carries).
    static void notePr(StringBuilder b, String name, NoteNumbering n, String inner) {
        if (n == null) {
            return;
        }
        boolean end = "endnotePr".equals(name);
        b.append("<w:").append(name).append('>');
        String[] pos = {"pageBottom", "beneathText", "sectEnd", "docEnd"};
        boolean posOk = end ? n.position >= NoteNumbering.POSITION_SECTION_END
                : n.position <= NoteNumbering.POSITION_BENEATH_TEXT;
        if (posOk) {
            b.append("<w:pos w:val=\"").append(pos[n.position]).append("\"/>");
        }
        String[] fmts = {"decimal", "lowerRoman", "upperRoman", "lowerLetter", "upperLetter", "chicago"};
        b.append("<w:numFmt w:val=\"").append(fmts[n.format]).append("\"/><w:numStart w:val=\"")
                .append(n.start).append("\"/>");
        if (n.restart != NoteNumbering.RESTART_CONTINUOUS) {
            b.append("<w:numRestart w:val=\"")
                    .append(n.restart == NoteNumbering.RESTART_PAGE ? "eachPage" : "eachSect").append("\"/>");
        }
        b.append(inner).append("</w:").append(name).append('>');
    }

    private String settingsNotes() {
        StringBuilder b = new StringBuilder();
        notePr(b, "footnotePr", doc.page.footnoteNumbering(), "");
        notePr(b, "endnotePr", doc.page.endnoteNumbering(), "");
        return b.toString();
    }

    // the protection of the section sectPr writes: -1 as its page keeps it, 0 off, 1 on
    private int sectionProtection = -1;

    private void sectPr(StringBuilder b, PageSpec p, boolean continuous, int index) {
        b.append("<w:sectPr>").append(sectionRefs.get(index));
        notePr(b, "footnotePr", p.footnoteNumbering(), "");
        notePr(b, "endnotePr", p.endnoteNumbering(), "");
        // the default spelled out, as Word and LibreOffice do
        // the first section's own start is not in the model, so it is always as read
        if (p.typeXml != null && (index == 0
                || (p.typeXml.indexOf("\"continuous\"") >= 0) == continuous)) {
            b.append(p.typeXml);
        } else {
            b.append("<w:type w:val=\"").append(continuous ? "continuous" : "nextPage").append("\"/>");
        }
        b.append("<w:pgSz w:w=\"").append(tw(p.width)).append("\" w:h=\"").append(tw(p.height))
                .append('"');
        if (p.width > p.height) {
            b.append(" w:orient=\"landscape\"");
        }
        b.append("/><w:pgMar w:top=\"").append(tw(p.top)).append("\" w:right=\"")
                .append(tw(p.right)).append("\" w:bottom=\"").append(tw(p.bottom))
                .append("\" w:left=\"").append(tw(p.left)).append("\" w:header=\"")
                .append(tw(p.headerEdge())).append("\" w:footer=\"")
                .append(tw(p.footerEdge())).append("\" w:gutter=\"0\"/>");
        if (p.paperSrcXml != null) {
            b.append(p.paperSrcXml);
        }
        if (p.pgBordersXml != null) {
            b.append(p.pgBordersXml);
        } else if (p.borderWidth > 0) {
            b.append("<w:pgBorders w:offsetFrom=\"page\">");
            String[] sides = {"top", "left", "bottom", "right"};
            float[] space = {p.top * 0.5f, p.left * 0.5f, p.bottom * 0.5f, p.right * 0.5f};
            for (int i = 0; i < 4; i++) {
                b.append("<w:").append(sides[i]).append(" w:val=\"single\" w:sz=\"")
                        .append(Math.max(2, Math.round(p.borderWidth * 8))).append("\" w:space=\"")
                        .append(Math.min(31, Math.round(space[i]))).append("\" w:color=\"")
                        .append(hex6(p.borderColor)).append("\"/>");
            }
            b.append("</w:pgBorders>");
        }
        if (p.lineNumbers > 0) {
            b.append("<w:lnNumType w:countBy=\"").append(p.lineNumbers)
                    .append("\" w:restart=\"newPage\"/>");
        }
        if (p.pgNumTypeXml != null) {
            b.append(p.pgNumTypeXml);
        } else if (p.numberFormat != PageSpec.NUMBER_DECIMAL || p.numberStart != 1) {
            String[] fmts = {"decimal", "lowerRoman", "upperRoman", "lowerLetter", "upperLetter"};
            b.append("<w:pgNumType w:fmt=\"").append(fmts[p.numberFormat]).append("\" w:start=\"")
                    .append(p.numberStart).append("\"/>");
        } else {
            // numbering that continues from the section before, in decimal
            b.append("<w:pgNumType w:fmt=\"decimal\"/>");
        }
        if (p.colsXml != null) {
            b.append(p.colsXml);
        } else if (p.columns > 1) {
            b.append("<w:cols w:num=\"").append(p.columns).append("\" w:space=\"")
                    .append(tw(p.columnGap)).append("\"/>");
        } else {
            b.append("<w:cols w:space=\"").append(tw(p.columnGap)).append("\"/>");
        }
        // the protection of a section a break opened is the break's (the first section has
        // none, so its kept w:formProt stands); a kept element that disagrees is replaced
        if (sectionProtection < 0 || DocxReader.formProtected(p.formProtXml) == (sectionProtection > 0)) {
            if (p.formProtXml != null) {
                b.append(p.formProtXml);
            } else if (sectionProtection > 0) {
                b.append("<w:formProt/>");
            }
        } else if (sectionProtection > 0) {
            b.append("<w:formProt/>");
        }
        if (p.verticalAlign != PageSpec.VALIGN_TOP) {
            b.append("<w:vAlign w:val=\"").append(p.verticalAlign == PageSpec.VALIGN_CENTER ? "center" : "bottom")
                    .append("\"/>");
        }
        if (p.noEndnoteXml != null) {
            b.append(p.noEndnoteXml);
        }
        HeaderFooters own = sectionOwn.get(index);
        if (own != null && own.hasFirst()) {
            b.append("<w:titlePg/>");
        }
        if (p.has(PageSpec.RTL)) {
            b.append("<w:bidi/>");
        }
        if (p.has(PageSpec.RTL_GUTTER)) {
            b.append("<w:rtlGutter/>");
        }
        if (p.linesPerPage > 0 || p.charsPerLine > 0) {
            b.append("<w:docGrid w:type=\"").append(p.charsPerLine > 0 ? "linesAndChars" : "lines")
                    .append('"');
            if (p.linesPerPage > 0) {
                b.append(" w:linePitch=\"")
                        .append(Math.round(p.contentHeight() / p.linesPerPage * 20)).append('"');
            }
            if (p.charsPerLine > 0) {
                // Word measures the character pitch from the 11 point default size in 4096ths
                b.append(" w:charSpace=\"")
                        .append(Math.round((p.contentWidth() / p.charsPerLine - 11) * 4096))
                        .append('"');
            }
            b.append("/>");
        } else {
            // no grid: Word's own spelling of it
            b.append("<w:docGrid w:linePitch=\"360\"/>");
        }
        if (p.footnoteColumnsXml != null) {
            b.append(p.footnoteColumnsXml);
        }
        if (p.sectPrChangeXml != null) {
            // CT_SectPr's last child
            b.append(p.sectPrChangeXml);
        }
        b.append("</w:sectPr>");
    }

    /// Writes the header and footer parts of every section and records the references each
    /// section's properties carry. A linked section carries none, which Word reads as "same as
    /// previous".
    private void headerParts() {
        List<HeaderFooters> own = new ArrayList<HeaderFooters>();
        HeaderFooters docSet = doc.headerFooters();
        docSet.hiddenDocx = doc.hiddenDocx;
        own.add(docSet);
        for (Block b : doc.blocks) {
            if (b instanceof SectionBreak) {
                own.add(((SectionBreak) b).headers);
            }
        }
        for (HeaderFooters h : own) {
            if (h != null && h.hasEven()) {
                evenAndOdd = true;
            }
        }
        boolean mark = doc.watermark.length() > 0;
        if (!evenAndOdd && doc.sourceEvenAndOdd) {
            // the file turned odd and even pages on with nothing to tell them apart (its even
            // parts equal the default ones): kept, and every even slot is written with the
            // default's content, so even pages show what odd ones do, as they did
            evenAndOdd = true;
        }
        for (HeaderFooters h : own) {
            sectionOwn.add(h);
            if (h == null) {
                sectionRefs.add("");
                continue;
            }
            StringBuilder refs = new StringBuilder();
            furniturePart(refs, "header", "hdr", "default", h.header,
                    !h.header.isEmpty() || mark);
            furniturePart(refs, "header", "hdr", "first", h.firstHeader, h.firstHeader != null);
            // with odd and even pages on, a section without its own even header would print
            // even pages bare: it gets its default one again
            furniturePart(refs, "header", "hdr", "even", h.evenHeader != null ? h.evenHeader
                    : h.header, evenAndOdd && (h.evenHeader != null || !h.header.isEmpty() || mark));
            furniturePart(refs, "footer", "ftr", "default", h.footer, !h.footer.isEmpty());
            furniturePart(refs, "footer", "ftr", "first", h.firstFooter, h.firstFooter != null);
            furniturePart(refs, "footer", "ftr", "even", h.evenFooter != null ? h.evenFooter
                    : h.footer, evenAndOdd && (h.evenFooter != null || !h.footer.isEmpty()));
            if (h.hiddenDocx != null) {
                // parts the section names for pages it does not show, as the file had them
                boolean[] shown = {h.firstHeader != null,
                    evenAndOdd && (h.evenHeader != null || !h.header.isEmpty() || mark),
                    h.firstFooter != null, evenAndOdd && (h.evenFooter != null || !h.footer.isEmpty())};
                String[] kinds = {"header", "header", "footer", "footer"};
                String[] types = {"first", "even", "first", "even"};
                for (int k = 0; k < 4; k++) {
                    if (!shown[k] && h.hiddenDocx[k] != null) {
                        keptFurniturePart(refs, kinds[k], types[k], h.hiddenDocx[k]);
                    }
                }
            }
            sectionRefs.add(refs.toString());
        }
    }

    /// The watermark paragraph Word itself writes into a header: a VML text path turned 315
    /// degrees, behind the text, centred on the margins.
    private void watermark(StringBuilder b) {
        b.append("<w:p><w:r><w:pict><v:shapetype id=\"_x0000_t136\" coordsize=\"21600,21600\" ")
                .append("o:spt=\"136\" adj=\"10800\" path=\"m@7,l@8,m@5,21600l@6,21600e\">")
                .append("<v:path textpathok=\"t\" o:connecttype=\"custom\"/>")
                .append("<v:textpath on=\"t\" fitshape=\"t\"/></v:shapetype>")
                .append("<v:shape id=\"PowerPlusWaterMarkObject1\" type=\"#_x0000_t136\" ")
                .append("style=\"position:absolute;margin-left:0;margin-top:0;width:468pt;")
                .append("height:117pt;rotation:315;z-index:-251657216;")
                .append("mso-position-horizontal:center;mso-position-horizontal-relative:margin;")
                .append("mso-position-vertical:center;mso-position-vertical-relative:margin\" ")
                .append("fillcolor=\"silver\" stroked=\"f\"><v:fill opacity=\".5\"/>")
                .append("<v:textpath style=\"font-family:&quot;Calibri&quot;;font-size:1pt\" string=\"");
        esc(b, doc.watermark);
        b.append("\"/></v:shape></w:pict></w:r></w:p>");
    }

    private void furniturePart(StringBuilder refs, String kind, String root, String type,
            List<Block> blocks, boolean present) {
        if (!present) {
            return;
        }
        String name = kind + (furniture.size() + 1) + ".xml";
        String id = "rIdH" + (furniture.size() + 1);
        List<String[]> saved = rels;
        rels = new ArrayList<String[]>();
        StringBuilder b = new StringBuilder(XML);
        b.append("<w:").append(root).append(NS)
                .append(" xmlns:v=\"urn:schemas-microsoft-com:vml\"")
                .append(" xmlns:o=\"urn:schemas-microsoft-com:office:office\">");
        boolean mark = "header".equals(kind) && doc.watermark.length() > 0;
        String kept = keptFurniture(blocks, mark ? doc.watermark : null);
        if (kept != null) {
            // unedited since it was read: the source part as written, styles and run
            // properties the model does not hold included
            rels = saved;
            keptFurniturePart(refs, kind, type, kept);
            return;
        }
        if (mark) {
            watermark(b);
        }
        blocks(b, blocks);
        if (blocks.isEmpty() && !mark) {
            // an empty first-page header still needs a paragraph
            b.append("<w:p/>");
        }
        b.append("</w:").append(root).append('>');
        furniture.add(new Object[] {name, b.toString(), rels});
        rels = saved;
        rels.add(new String[] {id, kind, name, ""});
        refs.append("<w:").append(kind).append("Reference w:type=\"").append(type)
                .append("\" r:id=\"").append(id).append("\"/>");
    }

    /// The source markup of the header or footer part `blocks` was read from, when it holds
    /// exactly the blocks read from it (blocks are immutable, so any edit replaces one); null
    /// otherwise.
    /// Writes a header or footer part as the file had it, and its reference into `refs`.
    private void keptFurniturePart(StringBuilder refs, String kind, String type, String kept) {
        String name = kind + (furniture.size() + 1) + ".xml";
        String id = "rIdH" + (furniture.size() + 1);
        furniture.add(new Object[] {name, XML + kept, new ArrayList<String[]>()});
        rels.add(new String[] {id, kind, name, ""});
        refs.append("<w:").append(kind).append("Reference w:type=\"").append(type)
                .append("\" r:id=\"").append(id).append("\"/>");
    }

    private String keptFurniture(List<Block> blocks, String mark) {
        if (doc.sourceFurniture == null || (blocks.isEmpty() && mark == null)) {
            return null;
        }
        for (Object[] f : doc.sourceFurniture) {
            Block[] read = (Block[]) f[0];
            Object readMark = f.length > 2 ? f[2] : null;
            if (read.length != blocks.size()
                    || (mark == null ? readMark != null : !mark.equals(readMark))) {
                continue;
            }
            boolean same = true;
            for (int i = 0; i < read.length && same; i++) {
                same = read[i] == blocks.get(i); //NOPMD CompareObjectsWithEquals - identity: blocks are immutable
            }
            if (same) {
                return (String) f[1];
            }
        }
        return null;
    }

    private static String tw(float pt) {
        return String.valueOf(Math.round(pt * 20));
    }

    // ------------------------------------------------------------------ package parts

    private String contentTypes() {
        StringBuilder b = new StringBuilder(XML);
        b.append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
                .append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-")
                .append("package.relationships+xml\"/><Default Extension=\"xml\" ContentType=")
                .append("\"application/xml\"/><Default Extension=\"png\" ContentType=\"image/png\"/>")
                .append("<Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/>")
                .append("<Default Extension=\"gif\" ContentType=\"image/gif\"/>")
                .append("<Default Extension=\"bin\" ContentType=\"application/octet-stream\"/>");
        String wp = "application/vnd.openxmlformats-officedocument.wordprocessingml.";
        override(b, "/word/document.xml", wp + "document.main+xml");
        override(b, "/word/styles.xml", wp + "styles+xml");
        override(b, "/word/numbering.xml", wp + "numbering+xml");
        override(b, "/word/settings.xml", wp + "settings+xml");
        override(b, "/word/theme/theme1.xml",
                "application/vnd.openxmlformats-officedocument.theme+xml");
        for (String n : doc.theme.sourcePartNames()) {
            override(b, "/" + n, DocTheme.pictureType(n.substring(n.lastIndexOf('.') + 1)));
        }
        override(b, "/word/footnotes.xml", wp + "footnotes+xml");
        override(b, "/word/endnotes.xml", wp + "endnotes+xml");
        if (!commentIds.isEmpty()) {
            override(b, "/word/comments.xml", wp + "comments+xml");
            override(b, "/word/commentsExtended.xml", wp + "commentsExtended+xml");
            if (hasDurableIds()) {
                override(b, "/word/commentsIds.xml", wp + "commentsIds+xml");
                override(b, "/word/commentsExtensible.xml", wp + "commentsExtensible+xml");
            }
        }
        if (!doc.sources.isEmpty()) {
            override(b, "/customXml/itemProps1.xml",
                    "application/vnd.openxmlformats-officedocument.customXmlProperties+xml");
        }
        for (Object[] f : furniture) {
            String name = (String) f[0];
            override(b, "/word/" + name, wp + (name.startsWith("header") ? "header" : "footer")
                    + "+xml");
        }
        for (String[] d : diagramParts) {
            override(b, "/" + d[0], "drawing".equals(d[1])
                    ? "application/vnd.ms-office.drawingml.diagramDrawing+xml"
                    : "application/vnd.openxmlformats-officedocument.drawingml."
                    + ("diagramQuickStyle".equals(d[1]) ? "diagramStyle" : d[1]) + "+xml");
        }
        for (String c : chartNames) {
            override(b, "/" + c, "application/vnd.openxmlformats-officedocument.drawingml.chart+xml");
        }
        override(b, "/docProps/core.xml", "application/vnd.openxmlformats-package.core-properties+xml");
        return b.append("</Types>").toString();
    }

    /// The theme part: the one the document was read from when the theme is unedited, that
    /// part with the edited colour and font schemes put in when it is, and [#themeXml(DocTheme)]
    /// for a theme that came from nowhere.
    static String keptTheme(DocTheme t) {
        String src = t.source();
        DocTheme was = t.original();
        if (src == null || was == null) {
            return themeXml(t);
        }
        if (was.encode().equals(t.encode())) {
            return src;
        }
        int lt = src.indexOf("<a:theme");
        if (lt < 0 || src.indexOf("<a:clrScheme") < 0 || src.indexOf("<a:fontScheme") < 0) {
            return themeXml(t);
        }
        String made = themeXml(t);
        String out = src;
        boolean colors = false;
        for (int i = 0; i < DocTheme.COLORS; i++) {
            colors |= was.color(i) != t.color(i);
        }
        if (colors) {
            out = RawXml.replace(out, "a:clrScheme", RawXml.element(made, "a:clrScheme"));
        }
        if (!was.majorFont.equals(t.majorFont) || !was.minorFont.equals(t.minorFont)) {
            out = RawXml.replace(out, "a:fontScheme", RawXml.element(made, "a:fontScheme"));
        }
        String ext = "<a:ext uri=\"urn:codenameone:theme\">";
        int at = made.indexOf(ext);
        String mine = made.substring(at, made.indexOf("</a:ext>", at) + 8);
        int had = out.indexOf(ext);
        if (had >= 0) {
            return out.substring(0, had) + mine + out.substring(out.indexOf("</a:ext>", had) + 8);
        }
        int end = out.lastIndexOf("</a:theme>");
        int list = out.lastIndexOf("</a:extLst>");
        if (list >= 0 && end > list && out.substring(list + 11, end).trim().length() == 0) {
            return out.substring(0, list) + mine + out.substring(list);
        }
        return end < 0 ? made : out.substring(0, end) + "<a:extLst>" + mine + "</a:extLst>"
                + out.substring(end);
    }

    /// The theme part: the palette as `a:clrScheme`, the fonts as `a:fontScheme`, the minimal
    /// format scheme Word requires, and the style set, spacing and effects, which DOCX keeps
    /// in styles rather than the theme, in an extension other readers skip.
    static String themeXml(DocTheme t) {
        StringBuilder b = new StringBuilder(XML);
        String a = "http://schemas.openxmlformats.org/drawingml/2006/main";
        b.append("<a:theme xmlns:a=\"").append(a).append("\" name=\"");
        esc(b, t.name);
        b.append("\"><a:themeElements><a:clrScheme name=\"");
        esc(b, t.name);
        b.append("\">");
        for (int i = 0; i < DocTheme.COLORS; i++) {
            b.append("<a:").append(DocTheme.schemeName(i)).append("><a:srgbClr val=\"")
                    .append(DrawingShape.hex(t.color(i))).append("\"/></a:")
                    .append(DocTheme.schemeName(i)).append('>');
        }
        b.append("</a:clrScheme><a:fontScheme name=\"");
        esc(b, t.name);
        b.append("\"><a:majorFont><a:latin typeface=\"");
        esc(b, t.majorFont);
        b.append("\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont>")
                .append("<a:minorFont><a:latin typeface=\"");
        esc(b, t.minorFont);
        b.append("\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont>")
                .append("</a:fontScheme><a:fmtScheme name=\"Office\"><a:fillStyleLst>");
        for (int i = 0; i < 3; i++) {
            b.append("<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>");
        }
        b.append("</a:fillStyleLst><a:lnStyleLst>");
        for (int i = 0; i < 3; i++) {
            b.append("<a:ln w=\"").append(6350 * (i + 1)).append("\"><a:solidFill>")
                    .append("<a:schemeClr val=\"phClr\"/></a:solidFill></a:ln>");
        }
        b.append("</a:lnStyleLst><a:effectStyleLst>");
        for (int i = 0; i < 3; i++) {
            b.append("<a:effectStyle><a:effectLst/></a:effectStyle>");
        }
        b.append("</a:effectStyleLst><a:bgFillStyleLst>");
        for (int i = 0; i < 3; i++) {
            b.append("<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>");
        }
        b.append("</a:bgFillStyleLst></a:fmtScheme></a:themeElements>")
                .append("<a:extLst><a:ext uri=\"urn:codenameone:theme\"><cn1theme v=\"");
        esc(b, t.encode());
        return b.append("\"/></a:ext></a:extLst></a:theme>").toString();
    }

    private static void override(StringBuilder b, String part, String type) {
        b.append("<Override PartName=\"").append(part).append("\" ContentType=\"").append(type)
                .append("\"/>");
    }

    private String core() {
        StringBuilder b = new StringBuilder(XML);
        b.append("<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/")
                .append("metadata/core-properties\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\">");
        b.append("<dc:title>");
        esc(b, doc.title == null ? "" : doc.title);
        b.append("</dc:title>");
        return b.append("</cp:coreProperties>").toString();
    }

    private String documentRels() {
        StringBuilder b = new StringBuilder(XML);
        b.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/")
                .append("relationships\">");
        rel(b, "rIdStyles", "styles", "styles.xml", false);
        rel(b, "rIdNumbering", "numbering", "numbering.xml", false);
        rel(b, "rIdSettings", "settings", "settings.xml", false);
        rel(b, "rIdTheme", "theme", "theme/theme1.xml", false);
        rel(b, "rIdFootnotes", "footnotes", "footnotes.xml", false);
        rel(b, "rIdEndnotes", "endnotes", "endnotes.xml", false);
        if (!commentIds.isEmpty()) {
            rel(b, "rIdComments", "comments", "comments.xml", false);
            b.append("<Relationship Id=\"rIdCommentsEx\" Type=\"http://schemas.microsoft.com/")
                    .append("office/2011/relationships/commentsExtended\" Target=\"")
                    .append("commentsExtended.xml\"/>");
            if (hasDurableIds()) {
                b.append("<Relationship Id=\"rIdCommentsIds\" Type=\"http://schemas.microsoft.com/")
                        .append("office/2016/09/relationships/commentsIds\" Target=\"")
                        .append("commentsIds.xml\"/><Relationship Id=\"rIdCommentsExt\" Type=\"")
                        .append("http://schemas.microsoft.com/office/2018/08/relationships/")
                        .append("commentsExtensible\" Target=\"commentsExtensible.xml\"/>");
            }
        }
        if (!doc.sources.isEmpty()) {
            rel(b, "rIdSources", "customXml", "../customXml/item1.xml", false);
        }
        for (String[] r : rels) {
            rel(b, r[0], r[1], r[2], "1".equals(r[3]));
        }
        return b.append("</Relationships>").toString();
    }

    private static void rel(StringBuilder b, String id, String type, String target,
            boolean external) {
        b.append("<Relationship Id=\"").append(id).append("\" Type=\"")
                .append(type.startsWith("http") ? "" : REL).append(type)
                .append("\" Target=\"");
        esc(b, target);
        b.append('"');
        if (external) {
            b.append(" TargetMode=\"External\"");
        }
        b.append("/>");
    }

    private static final String WRITER_STYLE_IDS = ",Normal,Heading1,Heading2,Heading3,Heading4,Heading5,"
            + "Heading6,Title,Quote,Code,ListParagraph,FootnoteReference,";

    /// Whether the docDefaults this writer emits switch widow control on: its own always
    /// do, a carried source copy only when its paragraph defaults name it.
    private boolean defaultsWidowOn() {
        String d = doc.sourceDocDefaults;
        if (d == null) {
            return true;
        }
        int at = d.indexOf("<w:widowControl");
        if (at < 0) {
            return false;
        }
        int end = d.indexOf('>', at);
        String tag = end < 0 ? d.substring(at) : d.substring(at, end);
        return tag.indexOf("\"0\"") < 0 && tag.indexOf("\"false\"") < 0 && tag.indexOf("\"off\"") < 0;
    }

    private String styles(CharSequence body) {
        StringBuilder b = new StringBuilder(XML);
        b.append("<w:styles").append(NS).append('>');
        String lang = doc.getLanguage();
        if (doc.sourceDocDefaults != null) {
            // the source's defaults, with the model's language in place of the one read
            // (an unchanged language may be the Normal style's, which the defaults need not state)
            String read = doc.sourceLanguage == null ? "" : doc.sourceLanguage;
            b.append(lang.equals(read) ? doc.sourceDocDefaults
                    : defaultsWithLanguage(doc.sourceDocDefaults, lang));
        } else {
            b.append("<w:docDefaults><w:rPrDefault><w:rPr>")
                    .append("<w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/>")
                    .append("<w:sz w:val=\"24\"/>");
            if (lang.length() > 0) {
                b.append("<w:lang w:val=\"");
                esc(b, lang);
                b.append("\"/>");
            }
            b.append("</w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:widowControl/></w:pPr></w:pPrDefault>")
                    .append("</w:docDefaults>");
        }
        b.append("<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\">")
                .append("<w:name w:val=\"Normal\"/><w:qFormat/></w:style>");
        String[] sizes = {"", "40", "32", "28", "26", "24", "22"};
        for (int i = 1; i <= 6; i++) {
            b.append("<w:style w:type=\"paragraph\" w:styleId=\"Heading").append(i)
                    .append("\"><w:name w:val=\"heading ").append(i)
                    .append("\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/>")
                    .append("<w:pPr><w:keepNext/><w:outlineLvl w:val=\"").append(i - 1)
                    .append("\"/></w:pPr><w:rPr><w:b/><w:sz w:val=\"").append(sizes[i])
                    .append("\"/></w:rPr></w:style>");
        }
        b.append("<w:style w:type=\"paragraph\" w:styleId=\"Title\"><w:name w:val=\"Title\"/>")
                .append("<w:basedOn w:val=\"Normal\"/><w:qFormat/><w:rPr><w:sz w:val=\"56\"/>")
                .append("</w:rPr></w:style>")
                .append("<w:style w:type=\"paragraph\" w:styleId=\"Quote\"><w:name w:val=\"Quote\"/>")
                .append("<w:basedOn w:val=\"Normal\"/><w:qFormat/><w:rPr><w:i/></w:rPr></w:style>")
                .append("<w:style w:type=\"paragraph\" w:styleId=\"Code\"><w:name w:val=\"Code\"/>")
                .append("<w:basedOn w:val=\"Normal\"/><w:rPr><w:rFonts w:ascii=\"Courier New\" ")
                .append("w:hAnsi=\"Courier New\"/></w:rPr></w:style>")
                .append("<w:style w:type=\"paragraph\" w:styleId=\"ListParagraph\"><w:name ")
                .append("w:val=\"List Paragraph\"/><w:basedOn w:val=\"Normal\"/></w:style>")
                .append("<w:style w:type=\"character\" w:styleId=\"FootnoteReference\"><w:name ")
                .append("w:val=\"footnote reference\"/><w:rPr><w:vertAlign w:val=\"superscript\"/>")
                .append("</w:rPr></w:style>");
        Set<String> names = new LinkedHashSet<String>(styleNames);
        for (StyleDef d : doc.styles) {
            names.add(d.name);
        }
        Set<String> written = new HashSet<String>();
        for (String name : names) {
            if (!written.add(styleId(name))) {
                continue;
            }
            StyleDef d = doc.styleDef(name);
            boolean character = d != null && d.character;
            String[] src = doc.sourceStyleIds == null ? null : doc.sourceStyleIds.get(name);
            if (WRITER_STYLE_IDS.indexOf("," + styleId(name) + ",") >= 0) {
                // the writer's own definition of that id is above (a source "List Paragraph")
                continue;
            }
            if (src != null && doc.sourceStyleDefs != null) {
                StyleDef read = doc.sourceStyleDefs.get(name);
                if (src[3] != null && (d == null ? read == null : d.equals(read))) {
                    // never edited: the source's own definition, whole
                    b.append(src[3]);
                    continue;
                }
            }
            b.append(character ? "<w:style w:type=\"character\"" : "<w:style w:type=\"paragraph\"");
            if (src == null) {
                b.append(" w:customStyle=\"1\"");
            } else if (src[1] != null) {
                b.append(" w:customStyle=\"");
                esc(b, src[1]);
                b.append('"');
            }
            b.append(" w:styleId=\"");
            esc(b, styleId(name));
            b.append("\"><w:name w:val=\"");
            esc(b, name);
            b.append("\"/>");
            if (src != null) {
                // the source's own links, which the model does not edit
                b.append(src[2]);
            } else {
                b.append(character ? "<w:qFormat/>" : "<w:basedOn w:val=\"Normal\"/><w:qFormat/>");
            }
            if (d != null) {
                b.append("<w:rPr>");
                if (d.font != null) {
                    b.append("<w:rFonts w:ascii=\"");
                    esc(b, d.font);
                    b.append("\" w:hAnsi=\"");
                    esc(b, d.font);
                    b.append("\"/>");
                }
                b.append(d.bold ? "<w:b/>" : "").append(d.italic ? "<w:i/>" : "")
                        .append(d.underline ? "<w:u w:val=\"single\"/>" : "");
                if (d.color != StyleDef.NO_COLOR) {
                    b.append("<w:color w:val=\"").append(hex6(d.color)).append("\"/>");
                }
                if (d.size > 0) {
                    b.append("<w:sz w:val=\"").append(Math.round(d.size * 2)).append("\"/>");
                }
                b.append("</w:rPr>");
            }
            b.append("</w:style>");
        }
        keepCarriedStyles(b, body, written);
        if (doc.sourceStyleIds != null && doc.sourceStyleDefs != null) {
            // a source definition of one of the writer's own ids that the model never edited
            // takes the place of the writer's, so its other properties are kept
            for (Map.Entry<String, String[]> e : doc.sourceStyleIds.entrySet()) {
                String[] src = e.getValue();
                if (src[3] == null || WRITER_STYLE_IDS.indexOf("," + src[0] + ",") < 0) {
                    continue;
                }
                StyleDef d = doc.styleDef(e.getKey());
                StyleDef read = doc.sourceStyleDefs.get(e.getKey());
                if (d == null ? read == null : d.equals(read)) {
                    replaceStyle(b, src[0], src[3]);
                }
            }
        }
        tableStyles(b, doc.blocks, new ArrayList<String>(), doc.sourceStyleIds);
        return b.append("</w:styles>").toString();
    }

    /// Appends the source's own definition of every style the written markup names that no
    /// paragraph the writer wrote did: one used only in carried markup, such as the text of a
    /// VML text box kept as read, and the styles those are based on. Without it such a
    /// paragraph names a style the file lacks and loses the list and look the style gave it.
    private void keepCarriedStyles(StringBuilder b, CharSequence body, Set<String> written) {
        if (doc.sourceStyleIds == null || doc.sourceStyleDefs == null) {
            return;
        }
        String text = body.toString();
        boolean added = true;
        while (added) {
            added = false;
            for (Map.Entry<String, String[]> e : doc.sourceStyleIds.entrySet()) {
                String[] src = e.getValue();
                if (src[3] == null || written.contains(src[0])
                        || WRITER_STYLE_IDS.indexOf("," + src[0] + ",") >= 0) {
                    continue;
                }
                String ref = " w:val=\"" + src[0] + "\"";
                if (text.indexOf("<w:pStyle" + ref) < 0 && text.indexOf("<w:rStyle" + ref) < 0
                        && b.indexOf("<w:basedOn" + ref) < 0) {
                    continue;
                }
                StyleDef d = doc.styleDef(e.getKey());
                StyleDef read = doc.sourceStyleDefs.get(e.getKey());
                if (d == null ? read == null : d.equals(read)) {
                    written.add(src[0]);
                    b.append(src[3]);
                    added = true;
                }
            }
        }
    }

    /// The source's table style of id `id` as written, when the fills its conditional parts
    /// give are `fills` (read as DocxReader reads them), else null.
    static String sourceTableStyle(Map<String, String[]> source, String id, int[] fills) {
        if (source == null || id == null) {
            return null;
        }
        String raw = null;
        for (String[] s : source.values()) {
            if (s[3] != null && id.equals(s[0]) && s[3].indexOf("w:type=\"table\"") >= 0) {
                raw = s[3];
                break;
            }
        }
        if (raw != null) {
            int[] read = {-1, -1, -1};
            String open = "<w:tblStylePr ";
            for (int at = raw.indexOf(open); at >= 0; at = raw.indexOf(open, at + 1)) {
                int gt = raw.indexOf('>', at);
                int end = raw.indexOf("</w:tblStylePr>", at);
                if (gt < 0) {
                    break;
                }
                String head = raw.substring(at, gt);
                int slot = head.indexOf("w:type=\"firstRow\"") >= 0 ? 0
                        : head.indexOf("w:type=\"band1Horz\"") >= 0 ? 1
                        : head.indexOf("w:type=\"firstCol\"") >= 0 ? 2 : -1;
                if (slot < 0 || end < 0) {
                    continue;
                }
                String body = raw.substring(gt, end);
                for (int sh = body.indexOf("<w:shd "); sh >= 0; sh = body.indexOf("<w:shd ", sh + 1)) {
                    int f = body.indexOf("w:fill=\"", sh);
                    int tagEnd = body.indexOf('>', sh);
                    if (f >= 0 && f < tagEnd) {
                        int q = body.indexOf('"', f + 8);
                        read[slot] = Table.hex(q < 0 ? "" : body.substring(f + 8, q));
                    }
                }
            }
            if (read[0] == fills[0] && read[1] == fills[1] && read[2] == fills[2]) {
                return raw;
            }
        }
        return null;
    }

    /// Writes each custom table style once, as a table style whose conditional parts carry
    /// its fills.
    private static void tableStyles(StringBuilder b, List<Block> blocks, List<String> done,
            Map<String, String[]> source) {
        for (Block block : blocks) {
            if (!(block instanceof Table)) {
                continue;
            }
            Table t = (Table) block;
            int[] fills = t.customStyleColors();
            if (fills != null && !done.contains(t.style())) {
                done.add(t.style());
                String kept = sourceTableStyle(source, t.style(), fills);
                if (kept != null) {
                    // the source's own definition, whose fills the model left as they were read:
                    // its borders, margins and conditional formats are kept with it
                    b.append(kept);
                    continue;
                }
                b.append("<w:style w:type=\"table\" w:customStyle=\"1\" w:styleId=\"");
                esc(b, t.style());
                b.append("\"><w:name w:val=\"");
                esc(b, t.style());
                b.append("\"/><w:basedOn w:val=\"TableGrid\"/>");
                String[] parts = {"firstRow", "band1Horz", "firstCol"};
                for (int i = 0; i < 3; i++) {
                    if (fills[i] >= 0) {
                        b.append("<w:tblStylePr w:type=\"").append(parts[i]).append("\"><w:tcPr><w:shd w:val=\"clear\" ")
                                .append("w:color=\"auto\" w:fill=\"").append(hex6(fills[i])).append("\"/></w:tcPr></w:tblStylePr>");
                    }
                }
                b.append("</w:style>");
            }
            for (int r = 0; r < t.rows(); r++) {
                for (int c = 0; c < t.columns(); c++) {
                    tableStyles(b, t.cell(r, c), done, source);
                }
            }
        }
    }

    private static boolean builtIn(String style) {
        return "Normal".equals(style) || "Title".equals(style) || "Quote".equals(style)
                || "Code".equals(style) || style.length() == 8 && style.startsWith("Heading")
                && style.charAt(7) >= '1' && style.charAt(7) <= '6';
    }

    /// The style id a custom style is written under: the id the source file gave it, so
    /// references from parts the save keeps (and the source definition the merge puts back)
    /// still match it; a style the model made gets an id derived from its name.
    /// Puts `raw` in place of the style element of `b` with the id `id`, when there is one.
    private static void replaceStyle(StringBuilder b, String id, String raw) {
        int at = b.indexOf("w:styleId=\"" + id + "\"");
        int start = at < 0 ? -1 : b.lastIndexOf("<w:style ", at);
        int end = start < 0 ? -1 : b.indexOf("</w:style>", at);
        if (end > 0) {
            b.replace(start, end + 10, raw);
        }
    }

    private String styleId(String name) {
        String[] kept = doc.sourceStyleIds == null ? null : doc.sourceStyleIds.get(name);
        if (kept != null) {
            return kept[0];
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x80 && Character.isLetterOrDigit(c)) {
                b.append(c);
            }
        }
        return "S" + b + Integer.toHexString(name.hashCode() & 0xffff);
    }

    private String numbering() {
        StringBuilder defs = new StringBuilder();
        abstractNum(defs, absOffset, true);
        abstractNum(defs, absOffset + 1, false);
        for (int i = 0; i < formatKeys.size(); i++) {
            String k = formatKeys.get(i);
            int colon = k.indexOf(':');
            customNum(defs, absOffset + 2 + i, k.substring(0, colon), k.substring(colon + 1));
        }
        StringBuilder nums = new StringBuilder();
        nums.append("<w:num w:numId=\"").append(numOffset + 1).append("\"><w:abstractNumId w:val=\"")
                .append(absOffset).append("\"/></w:num><w:num w:numId=\"").append(numOffset + 2)
                .append("\"><w:abstractNumId w:val=\"").append(absOffset + 1).append("\"/></w:num>");
        for (int i = 0; i < formatKeys.size(); i++) {
            nums.append("<w:num w:numId=\"").append(numOffset + 1000 + i)
                    .append("\"><w:abstractNumId w:val=\"").append(absOffset + 2 + i)
                    .append("\"/></w:num>");
        }
        for (int i = 0; i < restarts.size(); i += 3) {
            int level = restarts.get(i + 2).intValue() >> 16;
            int start = restarts.get(i + 2).intValue() & 0xffff;
            nums.append("<w:num w:numId=\"").append(restarts.get(i)).append("\"><w:abstractNumId ")
                    .append("w:val=\"").append(restarts.get(i + 1)).append("\"/><w:lvlOverride w:ilvl=\"")
                    .append(level).append("\"><w:startOverride w:val=\"").append(start)
                    .append("\"/></w:lvlOverride></w:num>");
        }
        String src = doc.sourceNumbering;
        if (src != null) {
            // the file's own definitions stay as they were, ids included (styles and kept
            // paragraphs name them); ours follow, every abstract definition before any num
            int end = src.lastIndexOf("</w:numbering>");
            int cleanup = src.indexOf("<w:numIdMacAtCleanup");
            int numsAt = cleanup >= 0 ? cleanup : end;
            int firstNum = src.indexOf("<w:num ");
            if (end > 0 && numsAt <= end) {
                int defsAt = firstNum >= 0 && firstNum < numsAt ? firstNum : numsAt;
                return src.substring(0, defsAt) + defs + src.substring(defsAt, numsAt) + nums
                        + src.substring(numsAt);
            }
        }
        return XML + "<w:numbering" + NS + '>' + defs + nums + "</w:numbering>";
    }

    /// The largest value of `attr` on an element named `tag` in `xml`, or -1.
    static int maxId(String xml, String tag, String attr) {
        int max = -1;
        if (xml == null) {
            return max;
        }
        String open = '<' + tag + ' ';
        for (int i = xml.indexOf(open); i >= 0; i = xml.indexOf(open, i + 1)) {
            int gt = xml.indexOf('>', i);
            int a = xml.indexOf(' ' + attr + "=\"", i);
            if (gt < 0 || a < 0 || a > gt) {
                continue;
            }
            int from = a + attr.length() + 3;
            int to = xml.indexOf('"', from);
            try {
                max = Math.max(max, Integer.parseInt(xml.substring(from, to)));
            } catch (NumberFormatException ignored) {
                // not a number: such an id names nothing
            }
        }
        return max;
    }

    /// The numbering the file gave this paragraph, when the paragraph is still the list item
    /// it was read as and that file's definitions are being written; null otherwise.
    private String keptList(Paragraph p) {
        if (doc.sourceNumbering == null || !keptListUnchanged(p)) {
            return null;
        }
        String id = p.sourceList.substring(0, p.sourceList.indexOf('|'));
        if (doc.sourceNumbering.indexOf("w:numId=\"" + id + "\"") < 0) {
            return null;
        }
        return id;
    }

    /// Whether the paragraph's list is still the one the file gave it.
    private static boolean keptListUnchanged(Paragraph p) {
        int bar = p.sourceList.indexOf('|');
        if (bar < 0) {
            return false;
        }
        String now = "|" + p.list + '|' + p.listFormat + '|' + p.listLevel + '|' + p.listStart;
        return p.sourceList.substring(bar).equals(now);
    }

    private static void abstractNum(StringBuilder b, int id, boolean bullet) {
        String[] bullets = {"\u2022", "o", "\u25aa"};
        String[] formats = {"decimal", "lowerLetter", "lowerRoman"};
        b.append("<w:abstractNum w:abstractNumId=\"").append(id)
                .append("\"><w:multiLevelType w:val=\"hybridMultilevel\"/>");
        for (int l = 0; l < 9; l++) {
            b.append("<w:lvl w:ilvl=\"").append(l).append("\"><w:start w:val=\"1\"/><w:numFmt ")
                    .append("w:val=\"").append(bullet ? "bullet" : formats[l % 3])
                    .append("\"/><w:lvlText w:val=\"")
                    .append(bullet ? bullets[l % 3] : "%" + (l + 1) + ".")
                    .append("\"/><w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"")
                    .append(720 * (l + 1)).append("\" w:hanging=\"360\"/></w:pPr></w:lvl>");
        }
        b.append("</w:abstractNum>");
    }

    // A list definition for a defined bullet or number format; a multilevel list's level shows
    // its parents' numbers.
    private static void customNum(StringBuilder b, int id, String kind, String format) {
        boolean bullet = Paragraph.BULLET.equals(kind);
        boolean multi = Paragraph.FORMAT_MULTILEVEL.equals(format);
        b.append("<w:abstractNum w:abstractNumId=\"").append(id).append("\"><w:multiLevelType w:val=\"")
                .append(multi ? "multilevel" : "hybridMultilevel").append("\"/>");
        for (int l = 0; l < 9; l++) {
            b.append("<w:lvl w:ilvl=\"").append(l).append("\"><w:start w:val=\"1\"/><w:numFmt w:val=\"")
                    .append(bullet ? "bullet" : multi ? "decimal" : format).append("\"/><w:lvlText w:val=\"");
            if (bullet) {
                esc(b, format);
            } else if (multi) {
                for (int k = 0; k <= l; k++) {
                    b.append('%').append(k + 1).append('.');
                }
            } else if (!Paragraph.FORMAT_NONE.equals(format)) {
                // a level with no label (numFmt none) shows nothing
                b.append('%').append(l + 1).append('.');
            }
            b.append("\"/><w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"").append(720 * (l + 1))
                    .append("\" w:hanging=\"360\"/></w:pPr></w:lvl>");
        }
        b.append("</w:abstractNum>");
    }

    private static String hex6(int rgb) {
        String h = Integer.toHexString(rgb & 0xffffff);
        while (h.length() < 6) {
            h = "0" + h;
        }
        return h;
    }

    private String notesPart(String root, String element, StringBuilder notes) {
        return XML + "<w:" + root + NS + "><w:" + element + " w:type=\"separator\" w:id=\"-1\">"
                + "<w:p><w:r><w:separator/></w:r></w:p></w:" + element + "><w:" + element
                + " w:type=\"continuationSeparator\" w:id=\"0\"><w:p><w:r>"
                + "<w:continuationSeparator/></w:r></w:p></w:" + element + ">" + notes + "</w:"
                + root + ">";
    }

    private String comments() {
        StringBuilder b = new StringBuilder(XML);
        b.append("<w:comments").append(NS).append(W14).append('>');
        for (Comment c : doc.comments) {
            if (!commentIds.containsKey(c.id)) {
                continue;
            }
            b.append("<w:comment w:id=\"").append(commentIds.get(c.id)).append('"');
            if (c.author != null) {
                b.append(" w:author=\"");
                esc(b, c.author);
                b.append('"');
            }
            if (c.date != null && c.date.length() > 0) {
                b.append(" w:date=\"");
                esc(b, c.date);
                b.append('"');
            }
            b.append('>');
            String text = c.text == null ? "" : c.text;
            String[] kept = doc.sourceCommentBodies == null ? null : doc.sourceCommentBodies.get(c.id);
            if (kept != null && kept[0].equals(text)) {
                // unedited: the source's own paragraphs, the last one under the id
                // commentsExtended names the comment by
                String body = kept[1];
                int last = Math.max(body.lastIndexOf("<w:p>"), body.lastIndexOf("<w:p "));
                b.append(body.substring(0, last + 4)).append(" w14:paraId=\"")
                        .append(paraId(commentIds.get(c.id).intValue())).append('"')
                        .append(body.substring(last + 4)).append("</w:comment>");
                continue;
            }
            if (sourceCommentBlocks(b, c, text)) {
                continue;
            }
            int from = 0;
            while (true) {
                int nl = text.indexOf('\n', from);
                String line = nl < 0 ? text.substring(from) : text.substring(from, nl);
                b.append("<w:p");
                if (nl < 0) {
                    // the last paragraph's id is how commentsExtended names the comment
                    b.append(" w14:paraId=\"").append(paraId(commentIds.get(c.id).intValue()))
                            .append('"');
                }
                b.append("><w:r>");
                textElement(b, "t", line);
                b.append("</w:r></w:p>");
                if (nl < 0) {
                    break;
                }
                from = nl + 1;
            }
            b.append("</w:comment>");
        }
        return b.append("</w:comments>").toString();
    }

    /// Writes an unedited comment whose source markup could not be repeated as it was (a
    /// table or a drawing in it) from the blocks it was read as, so its paragraphs and runs
    /// keep the properties they carried. A paragraph holding an object -- a drawing, a note,
    /// a field -- is written as its plain text, since its relationships belong to the main
    /// part. False, writing nothing, when the comment was edited or its last block is not a
    /// paragraph to take the comment's id.
    private boolean sourceCommentBlocks(StringBuilder b, Comment c, String text) {
        List<Block> blocks = doc.sourceCommentBlocks == null ? null : doc.sourceCommentBlocks.get(c.id);
        if (blocks == null || blocks.isEmpty() || !(blocks.get(blocks.size() - 1) instanceof Paragraph)) {
            return false;
        }
        StringBuilder plain = new StringBuilder();
        for (int i = 0; i < blocks.size(); i++) {
            if (i > 0) {
                plain.append('\n');
            }
            Document.appendPlainText(plain, blocks.get(i));
        }
        if (!plain.toString().equals(text)) {
            return false;
        }
        StringBuilder body = new StringBuilder();
        for (Block k : blocks) {
            if (!hasObject(k) || keptObjectsOnly(k)) {
                if (k instanceof Paragraph) {
                    paragraph(body, (Paragraph) k);
                } else if (k instanceof Table) {
                    table(body, (Table) k);
                } else {
                    return false;
                }
            } else if (k instanceof Paragraph) {
                StringBuilder t = new StringBuilder();
                Document.appendPlainText(t, k);
                body.append("<w:p><w:r>");
                textElement(body, "t", t.toString());
                body.append("</w:r></w:p>");
            } else {
                return false;
            }
        }
        String s = withAnnotationRun(body.toString(),
                doc.sourceCommentRefRuns == null ? null : doc.sourceCommentRefRuns.get(c.id));
        int last = Math.max(s.lastIndexOf("<w:p>"), s.lastIndexOf("<w:p "));
        if (last < 0) {
            return false;
        }
        b.append(s.substring(0, last + 4)).append(" w14:paraId=\"")
                .append(paraId(commentIds.get(c.id).intValue())).append('"')
                .append(s.substring(last + 4)).append("</w:comment>");
        return true;
    }

    /// True when `k` holds an inline object anywhere, a table through its cells.
    /// `body` with `run` (a comment's w:annotationRef run as read) put first in its first
    /// paragraph, after the paragraph properties; `body` itself when `run` is null.
    static String withAnnotationRun(String body, String run) {
        if (run == null) {
            return body;
        }
        int p = Math.min(Math.min(indexOrMax(body, "<w:p>"), indexOrMax(body, "<w:p ")),
                indexOrMax(body, "<w:p/>"));
        if (p == Integer.MAX_VALUE) {
            return body;
        }
        int at = body.indexOf('>', p) + 1;
        if (body.charAt(at - 2) == '/') {
            return body.substring(0, at - 2) + ">" + run + "</w:p>" + body.substring(at);
        }
        if (body.startsWith("<w:pPr>", at) || body.startsWith("<w:pPr ", at)) {
            int end = body.indexOf("</w:pPr>", at);
            if (end > 0) {
                at = end + 8;
            }
        }
        return body.substring(0, at) + run + body.substring(at);
    }

    private static int indexOrMax(String s, String find) {
        int i = s.indexOf(find);
        return i < 0 ? Integer.MAX_VALUE : i;
    }

    /// Whether every object in paragraph `k` is a picture kept as read (see Picture.runXml),
    /// whose relationships the package writer carries into the part it is written in.
    private static boolean keptObjectsOnly(Block k) {
        if (!(k instanceof Paragraph)) {
            return false;
        }
        RichText t = ((Paragraph) k).text;
        for (int i = 0; i < t.runCount(); i++) {
            Inline o = t.runObject(i);
            if (o == null) {
                continue;
            }
            if (!(o instanceof Picture) || ((Picture) o).runXml == null) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasObject(Block k) {
        if (k instanceof Paragraph) {
            RichText t = ((Paragraph) k).text;
            for (int i = 0; i < t.runCount(); i++) {
                if (t.runObject(i) != null) {
                    return true;
                }
            }
            return false;
        }
        if (k instanceof Table) {
            Table t = (Table) k;
            for (int r = 0; r < t.rows(); r++) {
                for (int c = 0; c < t.columns(); c++) {
                    for (Block cb : t.cell(r, c)) {
                        if (hasObject(cb)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
        return true;
    }

    private static final String W14 = " xmlns:w14=\"http://schemas.microsoft.com/office/word/2010/"
            + "wordml\" xmlns:mc=\"http://schemas.openxmlformats.org/markup-compatibility/2006\""
            + " mc:Ignorable=\"w14\"";

    private static final String BIB = "http://schemas.openxmlformats.org/officeDocument/2006/bibliography";

    /// A comment's paragraph id: eight hex digits below 0x80000000, as Word requires.
    static String paraId(int n) {
        String hex = Integer.toHexString(n);
        StringBuilder b = new StringBuilder("1");
        for (int i = hex.length(); i < 7; i++) {
            b.append('0');
        }
        return b.append(hex).toString();
    }

    /// Whether a written comment carries Word's durable id, which `commentsIds.xml` keeps.
    private boolean hasDurableIds() {
        for (Comment c : doc.comments) {
            if (c.durableId != null && commentIds.get(c.id) != null) {
                return true;
            }
        }
        return false;
    }

    /// Word's durable comment ids, by the paragraph id `comments.xml` gives each comment.
    private String commentsIds() {
        StringBuilder b = new StringBuilder(XML);
        b.append("<w16cid:commentsIds xmlns:w16cid=\"http://schemas.microsoft.com/office/word/")
                .append("2016/wordml/cid\" xmlns:mc=\"http://schemas.openxmlformats.org/")
                .append("markup-compatibility/2006\" mc:Ignorable=\"w16cid\">");
        for (Comment c : doc.comments) {
            Integer id = commentIds.get(c.id);
            if (id != null && c.durableId != null) {
                b.append("<w16cid:commentId w16cid:paraId=\"").append(paraId(id.intValue()))
                        .append("\" w16cid:durableId=\"");
                esc(b, c.durableId);
                b.append("\"/>");
            }
        }
        return b.append("</w16cid:commentsIds>").toString();
    }

    /// The UTC date of each comment with a durable id, which `comments.xml` has no place for.
    private String commentsExtensible() {
        StringBuilder b = new StringBuilder(XML);
        b.append("<w16cex:commentsExtensible xmlns:w16cex=\"http://schemas.microsoft.com/office/")
                .append("word/2018/wordml/cex\" xmlns:mc=\"http://schemas.openxmlformats.org/")
                .append("markup-compatibility/2006\" mc:Ignorable=\"w16cex\">");
        for (Comment c : doc.comments) {
            if (c.durableId != null && commentIds.get(c.id) != null) {
                b.append("<w16cex:commentExtensible w16cex:durableId=\"");
                esc(b, c.durableId);
                b.append('"');
                if (c.dateUtc != null) {
                    b.append(" w16cex:dateUtc=\"");
                    esc(b, c.dateUtc);
                    b.append('"');
                }
                b.append("/>");
            }
        }
        return b.append("</w16cex:commentsExtensible>").toString();
    }

    /// Resolved state and reply threads, which `comments.xml` has no place for.
    private String commentsExtended() {
        StringBuilder b = new StringBuilder(XML);
        b.append("<w15:commentsEx xmlns:w15=\"http://schemas.microsoft.com/office/word/2012/wordml\"")
                .append(" xmlns:mc=\"http://schemas.openxmlformats.org/markup-compatibility/2006\"")
                .append(" mc:Ignorable=\"w15\">");
        for (Comment c : doc.comments) {
            Integer id = commentIds.get(c.id);
            if (id == null) {
                continue;
            }
            b.append("<w15:commentEx w15:paraId=\"").append(paraId(id.intValue())).append('"');
            Integer parent = c.parentId == null ? null : commentIds.get(c.parentId);
            if (parent != null) {
                b.append(" w15:paraIdParent=\"").append(paraId(parent.intValue())).append('"');
            }
            b.append(" w15:done=\"").append(c.resolved ? '1' : '0').append("\"/>");
        }
        return b.append("</w15:commentsEx>").toString();
    }

    private String protection() {
        if (Document.NO_PROTECTION.equals(doc.protection)) {
            return "";
        }
        StringBuilder b = new StringBuilder("<w:documentProtection w:edit=\"");
        esc(b, doc.protection);
        return b.append("\" w:enforcement=\"1\"/>").toString();
    }

    /// The bibliography sources, as Word's `b:Sources` custom XML part.
    private String sources() {
        StringBuilder b = new StringBuilder(XML);
        b.append("<b:Sources SelectedStyle=\"\" xmlns:b=\"").append(BIB).append("\" xmlns=\"")
                .append(BIB).append("\">");
        for (Source src : doc.sources) {
            if (src.markup != null) {
                // unchanged since it was read: the source's own element, every part kept
                b.append(src.markup);
                continue;
            }
            b.append("<b:Source>");
            sourceField(b, "Tag", src.tag);
            sourceField(b, "SourceType", src.type);
            if (src.author.length() > 0) {
                b.append("<b:Author><b:Author><b:Corporate>");
                esc(b, src.author);
                b.append("</b:Corporate></b:Author></b:Author>");
            }
            sourceField(b, "Title", src.title);
            sourceField(b, "Year", src.year);
            sourceField(b, "Publisher", src.publisher);
            sourceField(b, "URL", src.url);
            b.append("</b:Source>");
        }
        return b.append("</b:Sources>").toString();
    }

    private static void sourceField(StringBuilder b, String name, String value) {
        if (value.length() > 0) {
            b.append("<b:").append(name).append('>');
            esc(b, value);
            b.append("</b:").append(name).append('>');
        }
    }

    // ------------------------------------------------------------------ blocks

    // the number Word names a chain of linked text boxes by
    private final Map<String, Integer> chainNumbers = new HashMap<String, Integer>();

    private int chainNumber(String chain) {
        Integer n = chainNumbers.get(chain);
        if (n == null) {
            n = Integer.valueOf(chainNumbers.size() + 1);
            chainNumbers.put(chain, n);
        }
        return n.intValue();
    }

    private void blocks(StringBuilder b, List<Block> list) {
        Map<String, List<String[]>> wraps = sdtByFirst();
        Map<String, Integer> at = null;
        List<String> closing = null;
        for (int i = 0; i < list.size(); i++) {
            Block block = list.get(i);
            List<String[]> starts = wraps == null ? null : wraps.get(block.id());
            if (starts != null) {
                if (at == null) {
                    at = new HashMap<String, Integer>();
                    for (int j = 0; j < list.size(); j++) {
                        at.put(list.get(j).id(), Integer.valueOf(j));
                    }
                }
                starts = clampToSection(starts, list, at);
                closing = openSdt(b, i, starts, at, closing);
            }
            // a source w:altChunk's placeholder: the chunk its wrapper just wrote stands in its place
            boolean chunk = isAltChunkPlaceholder(block);
            if (!chunk && block instanceof Paragraph) {
                paragraph(b, (Paragraph) block);
            } else if (block instanceof Table) {
                table(b, (Table) block);
            } else if (block instanceof Picture) {
                b.append("<w:p>");
                b.append("<w:r>");
                drawing(b, (Picture) block);
                b.append("</w:r></w:p>");
            }
            while (closing != null && !closing.isEmpty()
                    && closing.get(closing.size() - 1).equals(block.id())) {
                closing.remove(closing.size() - 1);
                b.append(closing.remove(closing.size() - 1));
            }
        }
    }

    /// Whether `block` is the unedited placeholder of a source w:altChunk (see
    /// Document#sourceAltChunks), which is written as the chunk and never as text.
    private boolean isAltChunkPlaceholder(Block block) {
        if (doc.sourceAltChunks == null || !(block instanceof Paragraph)) {
            return false;
        }
        String text = doc.sourceAltChunks.get(block.id());
        return text != null && text.equals(((Paragraph) block).text.plainText());
    }

    /// `starts` with each control whose last block lies in a later section of the document
    /// (the writer writes one section's blocks at a time) ended at the last block of `list`
    /// instead, so a control around a section break is kept around the part before it.
    private List<String[]> clampToSection(List<String[]> starts, List<Block> list,
            Map<String, Integer> at) {
        List<String[]> out = starts;
        boolean copied = false;
        for (int w = 0; w < starts.size(); w++) {
            String[] s = starts.get(w);
            if (at.containsKey(s[1]) || list.isEmpty() || !laterInDocument(s[0], s[1])) {
                continue;
            }
            if (!copied) {
                out = new ArrayList<String[]>(starts);
                copied = true;
            }
            out.set(w, new String[] {s[0], list.get(list.size() - 1).id(), s[2], s[3]});
        }
        return out;
    }

    private boolean laterInDocument(String first, String last) {
        boolean seen = false;
        for (Block k : doc.blocks) {
            if (k.id().equals(first)) {
                seen = true;
            } else if (seen && k.id().equals(last)) {
                return true;
            }
        }
        return false;
    }

    // the source content controls by the id of their first block, built on first use
    private Map<String, List<String[]>> sdtStarts;

    private Map<String, List<String[]>> sdtByFirst() {
        if (sdtStarts == null && doc.sourceSdt != null) {
            sdtStarts = new HashMap<String, List<String[]>>();
            for (String[] s : doc.sourceSdt) {
                List<String[]> l = sdtStarts.get(s[0]);
                if (l == null) {
                    l = new ArrayList<String[]>();
                    sdtStarts.put(s[0], l);
                }
                l.add(s);
            }
        }
        return sdtStarts;
    }

    /// Opens, before the block at `i`, each source content control in `starts` (innermost first)
    /// whose last block still follows in the list (`at` maps its ids to indexes), outermost
    /// first, and pushes its closing markup and last block id onto `closing` (id over markup).
    /// Returns the stack.
    private static List<String> openSdt(StringBuilder b, int i, List<String[]> starts,
            Map<String, Integer> at, List<String> closing) {
        for (int w = starts.size() - 1; w >= 0; w--) {
            String[] s = starts.get(w);
            Integer end = at.get(s[1]);
            if (end == null || end.intValue() < i) {
                continue;
            }
            if (closing != null && !closing.isEmpty()) {
                // nested inside a control still open, it has to close first
                Integer outer = at.get(closing.get(closing.size() - 1));
                if (outer == null || outer.intValue() < end.intValue()) {
                    continue;
                }
            }
            if (closing == null) {
                closing = new ArrayList<String>();
            }
            b.append(s[2]);
            closing.add(s[3]);
            closing.add(s[1]);
        }
        return closing;
    }

    /// The reference to the default paragraph style a source spelled out, carried in a
    /// paragraph's source markup so a save names it as the file did.
    static final String PSTYLE_OPEN = "<w:pStyle w:val=\"";

    /// The start of an explicit left alignment a source spelled out, carried the same way.
    static final String JC_OPEN = "<w:jc w:val=\"";

    /// The run a paragraph that starts with a column break opens with.
    private static final String COLUMN_BREAK_RUN = "<w:r><w:br w:type=\"column\"/></w:r>";

    /// The paragraph closing a section, holding its properties: formatted as the empty
    /// paragraph the source kept them in (its style, its paragraph mark), or bare.
    private void sectionParagraph(StringBuilder body, Paragraph mark, PageSpec page,
            boolean continuous, int index) {
        if (mark != null) {
            StringBuilder m = new StringBuilder();
            paragraph(m, mark);
            String s = m.toString();
            int close = s.lastIndexOf("</w:pPr>");
            // a column break the mark started with is its only run: the source's break
            // stays in the paragraph that holds the section's properties
            int runs = close;
            if (mark.columnBreak && s.startsWith(COLUMN_BREAK_RUN, close + "</w:pPr>".length())) {
                runs = close + "</w:pPr>".length() + COLUMN_BREAK_RUN.length();
            }
            if (s.startsWith("<w:p><w:pPr>") && close > 0 && s.indexOf("<w:p>", 1) < 0
                    && s.indexOf("<w:r>", runs) < 0 && s.indexOf("<w:r ", runs) < 0) {
                // the section's properties follow the mark's run properties and come
                // before a recorded change of the paragraph's own
                int change = s.indexOf("<w:pPrChange");
                int at = change > 0 && change < close ? change : close;
                body.append(s, 0, at);
                sectPr(body, page, continuous, index);
                body.append(s, at, s.length());
                return;
            }
        }
        body.append("<w:p><w:pPr>");
        sectPr(body, page, continuous, index);
        body.append("</w:pPr></w:p>");
    }

    /// Writes the paragraph toggle `elem` on when `value` is, and off when it is not but
    /// the written style hierarchy of `style` would turn it on -- unless the carried
    /// `markup` already states it off.
    private void toggle(StringBuilder b, String elem, boolean value, String style,
            String markup) {
        if (value) {
            b.append("<w:").append(elem).append("/>");
        } else if (markup.indexOf("<w:" + elem + " w:val=\"0\"") < 0) {
            if (styleToggle(style, elem) == 1) {
                b.append("<w:").append(elem).append(" w:val=\"0\"/>");
            }
        }
    }

    /// What the styles part this writer emits says of the paragraph toggle `elem` for the
    /// paragraph style `style`, following basedOn: 1 on, 0 off, -1 when no style in the
    /// chain names it.
    int styleToggle(String style, String elem) {
        String id = builtIn(style) ? style : styleId(style);
        for (int depth = 0; id != null && depth < 16; depth++) {
            String m = writtenStyle(id);
            if (m == null) {
                return -1;
            }
            int ppr = m.indexOf("<w:pPr>");
            if (ppr >= 0) {
                int end = m.indexOf("</w:pPr>", ppr);
                int change = m.indexOf("<w:pPrChange", ppr);
                if (change >= 0 && (end < 0 || change < end)) {
                    end = change;
                }
                int v = onOffIn(m, ppr, end < 0 ? m.length() : end, elem);
                if (v >= 0) {
                    return v;
                }
            }
            id = basedOn(m);
        }
        return -1;
    }

    private static String basedOn(String m) {
        int at = m.indexOf("<w:basedOn ");
        if (at < 0) {
            return null;
        }
        int v = m.indexOf("w:val=\"", at);
        int end = v < 0 ? -1 : m.indexOf('"', v + 7);
        return end < 0 ? null : m.substring(v + 7, end);
    }

    /// The on/off value (1 or 0) of the first `elem` element between `from` and `to`, or -1.
    private static int onOffIn(String m, int from, int to, String elem) {
        String open = "<w:" + elem;
        int at = m.indexOf(open, from);
        while (at >= 0 && at < to) {
            int after = at + open.length();
            char c = after < m.length() ? m.charAt(after) : '>';
            if (c == '/' || c == '>' || c == ' ') {
                int end = m.indexOf('>', at);
                String tag = end < 0 ? m.substring(at) : m.substring(at, end);
                return tag.indexOf("\"0\"") < 0 && tag.indexOf("\"false\"") < 0
                        && tag.indexOf("\"off\"") < 0 ? 1 : 0;
            }
            at = m.indexOf(open, at + 1);
        }
        return -1;
    }

    /// The definition of style `id` as styles() writes it, reduced to what toggles read:
    /// the source's own markup when carried whole, else its links (an edited definition
    /// keeps no paragraph properties), else the writer's own.
    private String writtenStyle(String id) {
        if (doc.sourceStyleIds != null) {
            for (Map.Entry<String, String[]> e : doc.sourceStyleIds.entrySet()) {
                String[] src = e.getValue();
                if (id.equals(src[0])) {
                    return sourceStyle(e.getKey(), src, id);
                }
            }
        }
        return ownStyle(id);
    }

    private String sourceStyle(String name, String[] src, String id) {
        StyleDef d = doc.styleDef(name);
        StyleDef read = doc.sourceStyleDefs == null ? null : doc.sourceStyleDefs.get(name);
        if (src[3] != null && doc.sourceStyleDefs != null && (d == null ? read == null : d.equals(read))) {
            return src[3];
        }
        if (WRITER_STYLE_IDS.indexOf("," + id + ",") < 0) {
            return src[2] == null ? "" : src[2];
        }
        return ownStyle(id);
    }

    /// The writer's own definition of `id`, reduced as writtenStyle() says.
    private static String ownStyle(String id) {
        if ("Normal".equals(id)) {
            return "";
        }
        if (id.startsWith("Heading") && id.length() == 8) {
            return "<w:basedOn w:val=\"Normal\"/><w:pPr><w:keepNext/></w:pPr>";
        }
        return "<w:basedOn w:val=\"Normal\"/>";
    }

    private void paragraph(StringBuilder b, Paragraph p) {
        String subDoc = subDocs.get(p.id);
        if (subDoc != null) {
            String id = "rIdS" + rels.size();
            rels.add(new String[] {id, "subDocument", subDoc, "1"});
            b.append("<w:p><w:subDoc r:id=\"").append(id).append("\"/></w:p>");
            return;
        }
        dropCapFrame(b, p);
        b.append("<w:p><w:pPr>");
        int inner = b.length();
        if (!"Normal".equals(p.style)) {
            if (!builtIn(p.style)) {
                styleNames.add(p.style);
            }
            b.append("<w:pStyle w:val=\"");
            esc(b, builtIn(p.style) ? p.style : styleId(p.style));
            b.append("\"/>");
        }
        toggle(b, "keepNext", p.keepNext, p.style, p.propMarkup);
        toggle(b, "pageBreakBefore", p.pageBreak, p.style, p.propMarkup);
        toggle(b, "keepLines", p.keepLines, p.style, p.propMarkup);
        // the model's default is widow control on; Word's, when nothing in the style
        // hierarchy names it, is off. The writer's own docDefaults turn it on, so only an
        // off paragraph needs saying -- unless the source's docDefaults are carried and
        // leave it off, when an on paragraph has to say so instead
        int styleWidow = styleToggle(p.style, "widowControl");
        if (!p.widowControl) {
            b.append("<w:widowControl w:val=\"0\"/>");
        } else if (!defaultsWidowOn() || styleWidow == 0) {
            // stated wherever the defaults leave it off, even under a style that turns it
            // on (a source states it there too), and under a style that turns it off
            b.append("<w:widowControl/>");
        }
        if (!Paragraph.NO_LIST.equals(p.list)) {
            boolean bullet = Paragraph.BULLET.equals(p.list);
            String key = p.list + ":" + p.listFormat;
            int abs;
            int base;
            if (p.listFormat.length() == 0) {
                abs = absOffset + (bullet ? 0 : 1);
                base = numOffset + (bullet ? 1 : 2);
            } else {
                int i = formatKeys.indexOf(key);
                if (i < 0) {
                    i = formatKeys.size();
                    formatKeys.add(key);
                }
                abs = absOffset + 2 + i;
                base = numOffset + 1000 + i;
            }
            int num = base;
            String kept = keptList(p);
            if (kept != null) {
                num = -1;
            } else if (!bullet) {
                Integer cur = currentNum.get(key);
                num = cur == null ? base : cur.intValue();
                if (p.listStart > 0) {
                    num = numOffset + 3 + restarts.size() / 3;
                    restarts.add(Integer.valueOf(num));
                    restarts.add(Integer.valueOf(abs));
                    restarts.add(Integer.valueOf(p.listLevel << 16 | Math.min(0xffff, p.listStart)));
                    currentNum.put(key, Integer.valueOf(num));
                }
            }
            b.append("<w:numPr><w:ilvl w:val=\"").append(p.listLevel).append("\"/><w:numId w:val=\"");
            if (kept != null) {
                esc(b, kept);
            } else {
                b.append(num);
            }
            b.append("\"/></w:numPr>");
        } else {
            // a paragraph out of any list that the file still gave a numbering: numId 0, which
            // cancels the list of its style, or a definition whose level shows no number
            String kept = p.sourceList.startsWith("0|") && keptListUnchanged(p) ? "0" : keptList(p);
            if (kept != null) {
                b.append("<w:numPr><w:ilvl w:val=\"").append(p.listLevel)
                        .append("\"/><w:numId w:val=\"");
                esc(b, kept);
                b.append("\"/></w:numPr>");
            }
        }
        if (p.borders != 0) {
            b.append("<w:pBdr>");
            String[] sides = {"top", "left", "bottom", "right"};
            int[] bits = {Paragraph.BORDER_TOP, Paragraph.BORDER_LEFT, Paragraph.BORDER_BOTTOM,
                Paragraph.BORDER_RIGHT};
            for (int i = 0; i < 4; i++) {
                if ((p.borders & bits[i]) != 0) {
                    b.append("<w:").append(sides[i]).append(" w:val=\"single\" w:sz=\"")
                            .append(Math.max(2, Math.round(p.borderWidth * 8)))
                            .append("\" w:space=\"1\" w:color=\"").append(hex6(p.borderColor))
                            .append("\"/>");
                }
            }
            b.append("</w:pBdr>");
        }
        if (p.shading >= 0) {
            b.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"").append(hex6(p.shading))
                    .append("\"/>");
        }
        b.append("<w:spacing w:before=\"").append(tw(p.before)).append("\" w:after=\"")
                .append(tw(p.after)).append("\" w:line=\"").append(Math.round(p.lineSpacing * 240))
                .append("\" w:lineRule=\"auto\"/>");
        if (!p.tabs.isEmpty()) {
            b.append("<w:tabs>");
            for (TabStop t : p.tabs) {
                b.append("<w:tab w:val=\"").append(t.alignment).append('"');
                if (t.leader != 0) {
                    b.append(" w:leader=\"").append(t.leader == '.' ? "dot" : t.leader == '-'
                            ? "hyphen" : "underscore").append('"');
                }
                b.append(" w:pos=\"").append(tw(t.position)).append("\"/>");
            }
            b.append("</w:tabs>");
        }
        if (p.indent != 0 || p.firstLine != 0 || p.rightIndent != 0 || p.statedIndent != 0) {
            // indents the file stated are stated again, zeros too: a zero overrides the
            // indent of the paragraph's style or list level, and leaving it out restores that.
            // A side the file left to the style or list stays unstated: the model holds no list
            // level's indent, so a zero written there would be invented
            b.append("<w:ind");
            if (p.indent != 0 || p.statedIndent == 0
                    || (p.statedIndent & Paragraph.STATED_LEFT) != 0) {
                b.append(" w:left=\"").append(tw(p.indent)).append('"');
            }
            if (p.rightIndent != 0 || (p.statedIndent & Paragraph.STATED_RIGHT) != 0) {
                b.append(" w:right=\"").append(tw(p.rightIndent)).append('"');
            }
            if ((p.statedIndent & Paragraph.STATED_FIRST) != 0 && p.firstLine == 0) {
                b.append(" w:firstLine=\"0\"");
            } else if (p.firstLine > 0) {
                b.append(" w:firstLine=\"").append(tw(p.firstLine)).append('"');
            } else if (p.firstLine < 0) {
                b.append(" w:hanging=\"").append(tw(-p.firstLine)).append('"');
            }
            b.append("/>");
        }
        if (p.rtl) {
            b.append("<w:bidi/>");
        } else if (p.ltr) {
            // an explicit override of a right to left section
            b.append("<w:bidi w:val=\"0\"/>");
        }
        if (!Paragraph.LEFT.equals(p.align)) {
            b.append("<w:jc w:val=\"").append(Paragraph.JUSTIFY.equals(p.align) ? "both"
                    : p.align).append("\"/>");
        }
        if (p.outlineLevel > 0 && !p.isHeading()) {
            b.append("<w:outlineLvl w:val=\"").append(p.outlineLevel - 1).append("\"/>");
        }
        if (p.propMarkup.length() > 0) {
            String carried = p.propMarkup;
            if (!"Normal".equals(p.style)) {
                // restyled after it was read: its own pStyle is already written above
                carried = dropCarried(carried, PSTYLE_OPEN);
            }
            if (p.pageBreak) {
                // given a page break after it was read: the writer's own element says so
                carried = dropCarried(carried, "<w:pageBreakBefore ");
            }
            if (p.keepNext) {
                carried = dropCarried(carried, "<w:keepNext ");
            }
            if (p.keepLines) {
                carried = dropCarried(carried, "<w:keepLines ");
            }
            if (p.borders != 0) {
                // given a border after it was read: a carried "none" would contradict it
                int at = carried.indexOf("<w:pBdr");
                int end = at < 0 ? -1 : carried.indexOf("</w:pBdr>", at);
                if (end >= 0) {
                    carried = carried.substring(0, at) + carried.substring(end + 9);
                } else if (at >= 0) {
                    carried = dropCarried(carried, "<w:pBdr");
                }
            }
            if (!Paragraph.LEFT.equals(p.align)) {
                // realigned after it was read: its own jc is already written above
                carried = dropCarried(carried, JC_OPEN);
            }
            String sorted = schemaOrder(b.substring(inner) + carried, PPR_ORDER);
            b.setLength(inner);
            b.append(sorted);
        }
        // a tracked formatting change, the schema's last child; dropped once the format the
        // file recorded it against has been changed again
        b.append(p.formatChange());
        b.append("</w:pPr>");
        if (p.columnBreak) {
            b.append(COLUMN_BREAK_RUN);
        }
        int[] marks = new int[p.bookmarks.size()];
        int mi = 0;
        for (String n : p.bookmarks) {
            marks[mi] = bookmarkId(n);
            b.append("<w:bookmarkStart w:id=\"").append(marks[mi++]).append("\" w:name=\"");
            esc(b, n);
            b.append("\"/>");
        }
        permissions(b, p.permBefore);
        runs(b, p.id, dropCapBody(p));
        for (int i = 0; i < mi; i++) {
            b.append("<w:bookmarkEnd w:id=\"").append(marks[i]).append("\"/>");
        }
        permissions(b, p.permAfter);
        b.append("</w:p>");
    }

    /// Permission ids whose start was written, and those whose end was.
    private final Set<String> permStarted = new HashSet<String>();
    private final Set<String> permEnded = new HashSet<String>();

    /// The start mark written for each permission id, so one whose end never came can be
    /// taken out again.
    private final Map<String, String> permStartMarks = new HashMap<String, String>();

    /// Removes every permission start written to the body whose end was not: the paragraph
    /// holding the end was deleted, and an unmatched `w:permStart` is a range Word cannot
    /// close. Dropping the start keeps the rest of the document out of the range.
    private void dropUnclosedPermissions(StringBuilder body) {
        for (Map.Entry<String, String> e : permStartMarks.entrySet()) {
            if (permEnded.contains(e.getKey())) {
                continue;
            }
            String m = e.getValue();
            int at = body.indexOf(m);
            if (at >= 0) {
                body.delete(at, at + m.length());
            }
        }
    }

    /// Writes editing permission marks: a start once per id, and an end only after its start,
    /// so a split or copied paragraph cannot repeat a range or close one never opened.
    private void permissions(StringBuilder b, List<String> marks) {
        for (String m : marks) {
            int at = m.indexOf(" w:id=\"");
            int nameEnd = 3;
            while (nameEnd < m.length() && m.charAt(nameEnd) != ' ' && m.charAt(nameEnd) != '/'
                    && m.charAt(nameEnd) != '>') {
                nameEnd++;
            }
            String name = m.substring(3, nameEnd);
            if ("hyperlink".equals(name) || "smartTag".equals(name) || "customXml".equals(name)) {
                // an empty link, smart tag or custom XML element read as a mark: nothing to pair
                b.append(m);
                continue;
            }
            boolean start = name.endsWith("Start");
            // custom XML ranges share this bookkeeping, keyed by kind so ids cannot collide
            String kind = name.substring(0, name.length() - (start ? 5 : 3));
            String id = kind + ":"
                    + (at < 0 ? "" : m.substring(at + 7, Math.max(at + 7, m.indexOf('"', at + 7))));
            if (start) {
                if (permStarted.add(id)) {
                    permStartMarks.put(id, m);
                    b.append(m);
                }
            } else if (permStarted.contains(id) && permEnded.add(id)) {
                b.append(m);
            }
        }
    }

    private int bookmarkId = 1000;
    private final Set<Integer> usedBookmarkIds = new HashSet<Integer>();
    private Set<Integer> sourceBookmarkValues;

    private Set<Integer> sourceBookmarkValues() {
        if (sourceBookmarkValues == null) {
            sourceBookmarkValues = new HashSet<Integer>();
            if (doc.sourceBookmarkIds != null) {
                sourceBookmarkValues.addAll(doc.sourceBookmarkIds.values());
            }
        }
        return sourceBookmarkValues;
    }

    /// The id a bookmark is written with: the one it had in the source file while no other
    /// bookmark of this save took it, otherwise a fresh one no source bookmark uses.
    private int bookmarkId(String name) {
        Integer kept = doc.sourceBookmarkIds == null ? null : doc.sourceBookmarkIds.get(name);
        if (kept != null && usedBookmarkIds.add(kept)) {
            return kept.intValue();
        }
        while (true) {
            Integer fresh = Integer.valueOf(bookmarkId++);
            if (!sourceBookmarkValues().contains(fresh) && usedBookmarkIds.add(fresh)) {
                return fresh.intValue();
            }
        }
    }

    /// `carried` without the empty element that starts with `open`.
    private static String dropCarried(String carried, String open) {
        int at = carried.indexOf(open);
        int end = at < 0 ? -1 : carried.indexOf("/>", at);
        return end < 0 ? carried : carried.substring(0, at) + carried.substring(end + 2);
    }

    // Word keeps a drop cap in a framed paragraph of its own before the one it starts: the
    // frame carries the first letter, and the body the rest.
    private RichText dropCapBody(Paragraph p) {
        if (p.dropCapLines <= 0 || p.text.length() < 2 || p.text.objectAt(0) != null) {
            return p.text;
        }
        return p.text.substring(1, p.text.length());
    }

    private void dropCapFrame(StringBuilder b, Paragraph p) {
        if (p.dropCapLines <= 0 || p.text.length() < 2 || p.text.objectAt(0) != null) {
            return;
        }
        b.append("<w:p><w:pPr><w:keepNext/><w:framePr w:dropCap=\"")
                .append(p.dropCapMargin ? "margin" : "drop").append("\" w:lines=\"")
                .append(p.dropCapLines).append("\" w:wrap=\"around\" w:vAnchor=\"text\" w:hAnchor=\"text\"/>")
                .append("<w:spacing w:before=\"0\" w:after=\"0\" w:line=\"")
                .append(Math.round(p.dropCapLines * 240f)).append("\" w:lineRule=\"exact\"/></w:pPr>");
        runs(b, p.id + "-dc", p.text.substring(0, 1));
        b.append("</w:p>");
    }

    /// Comment anchors that fall inside this paragraph, as offset to markup.
    private Map<Integer, StringBuilder> anchors(String paragraphId) {
        Map<Integer, StringBuilder> out = new LinkedHashMap<Integer, StringBuilder>();
        for (Comment c : doc.comments) {
            Integer id = commentIds.get(c.id);
            if (id == null) {
                continue;
            }
            if (paragraphId.equals(c.startId)) {
                marker(out, c.start).append("<w:commentRangeStart w:id=\"").append(id)
                        .append("\"/>");
            }
            if (paragraphId.equals(c.endId)) {
                StringBuilder m = marker(out, c.end);
                m.append("<w:commentRangeEnd w:id=\"").append(id).append("\"/>");
                boolean inserted = c.revision != null && Revision.INSERT.equals(c.revision.kind);
                if (inserted) {
                    // the comment is itself a tracked insertion: its reference run is inserted
                    revisionMark(m, "w:ins", c.revision);
                    m.setLength(m.length() - 2);
                    m.append('>');
                }
                m.append("<w:r>");
                String props = doc.sourceCommentRefProps == null ? null
                        : doc.sourceCommentRefProps.get(c.id);
                if (props != null) {
                    m.append(props);
                } else if (doc.sourceCommentStyle != null) {
                    m.append("<w:rPr><w:rStyle w:val=\"").append(doc.sourceCommentStyle)
                            .append("\"/></w:rPr>");
                }
                m.append("<w:commentReference w:id=\"").append(id)
                        .append("\"/></w:r>");
                if (inserted) {
                    m.append("</w:ins>");
                }
            }
        }
        return out;
    }

    private static StringBuilder marker(Map<Integer, StringBuilder> m, int offset) {
        Integer k = Integer.valueOf(Math.max(0, offset));
        StringBuilder b = m.get(k);
        if (b == null) {
            b = new StringBuilder();
            m.put(k, b);
        }
        return b;
    }

    private void runs(StringBuilder b, String paragraphId, RichText text) {
        Map<Integer, StringBuilder> anchors = paragraphId == null
                ? new LinkedHashMap<Integer, StringBuilder>() : anchors(paragraphId);
        int offset = 0;
        String wrap = "";
        for (int i = 0; i < text.runCount(); i++) {
            String s = text.runText(i);
            TextStyle style = text.runStyle(i);
            Inline object = text.runObject(i);
            int start = 0;
            while (start < s.length()) {
                StringBuilder a = anchors.remove(Integer.valueOf(offset + start));
                if (a != null) {
                    b.append(a);
                }
                int end = s.length();
                for (Integer k : anchors.keySet()) {
                    int rel = k.intValue() - offset;
                    if (rel > start && rel < end) {
                        end = rel;
                    }
                }
                if (!style.wrap.equals(wrap)) {
                    // the tags both share stay open; only the inner ones change
                    int keep = sharedWrap(wrap, style.wrap);
                    closeWrap(b, wrap.substring(keep));
                    wrap = style.wrap;
                    b.append(wrap, keep, wrap.length());
                }
                if (object != null) {
                    inlineObject(b, object, style);
                } else {
                    run(b, s.substring(start, end), style);
                }
                start = end;
            }
            offset += s.length();
        }
        closeWrap(b, wrap);
        for (StringBuilder rest : anchors.values()) {
            b.append(rest);
        }
    }

    /// The length of the outer smart tags `a` and `b` open alike: a common prefix that ends
    /// where a tag of each starts (or at the end of either).
    static int sharedWrap(String a, String b) {
        int best = 0;
        int n = Math.min(a.length(), b.length());
        for (int i = 1; i <= n; i++) {
            if (a.charAt(i - 1) != b.charAt(i - 1)) {
                break;
            }
            if (wrapBoundary(a, i) && wrapBoundary(b, i)) {
                best = i;
            }
        }
        return best;
    }

    private static boolean wrapBoundary(String w, int i) {
        return i == w.length() || wrapOpener(w, i) != null;
    }

    /// The end markup of the wrapper whose start tag begins at `i` of a TextStyle.wrap, or null
    /// when none does: a smart tag, custom XML markup, or an inline content control kept as read.
    private static String wrapOpener(String w, int i) {
        if (w.startsWith("<w:smartTag ", i) || w.startsWith("<w:smartTag>", i)) {
            return "</w:smartTag>";
        }
        if (w.startsWith("<w:customXml ", i) || w.startsWith("<w:customXml>", i)) {
            return "</w:customXml>";
        }
        if (w.startsWith("<w:sdt ", i) || w.startsWith("<w:sdt>", i)) {
            return "</w:sdtContent></w:sdt>";
        }
        if (w.startsWith("<w:dir ", i)) {
            return "</w:dir>";
        }
        if (w.startsWith("<w:bdo ", i)) {
            return "</w:bdo>";
        }
        return null;
    }

    /// Ends the wrappers `wrap` opened (see TextStyle.wrap), innermost first.
    private static void closeWrap(StringBuilder b, String wrap) {
        List<String> ends = new ArrayList<String>();
        for (int at = wrap.indexOf('<'); at >= 0; at = wrap.indexOf('<', at + 1)) {
            String end = wrapOpener(wrap, at);
            if (end != null) {
                ends.add(end);
            }
        }
        for (int k = ends.size() - 1; k >= 0; k--) {
            b.append(ends.get(k));
        }
    }

    /// Whether the run's link is written as the `HYPERLINK` field it was read from: while the
    /// link is still the one the field's instruction names.
    private static boolean fieldLink(TextStyle style) {
        return style.linkField.length() > 0 && style.link != null && style.link.length() > 0
                && style.link.equals(DocxReader.hyperlinkTarget(style.linkField));
    }

    private void open(StringBuilder b, TextStyle style) {
        // a link read from a HYPERLINK field writes its field runs inside the revision, below
        if (!fieldLink(style) && style.link != null && style.link.length() > 0) {
            if (style.link.startsWith("#")) {
                b.append("<w:hyperlink w:anchor=\"");
                esc(b, style.link.substring(1));
                b.append("\">");
            } else {
                String id = "rIdL" + rels.size();
                rels.add(new String[] {id, "hyperlink", style.link, "1"});
                b.append("<w:hyperlink r:id=\"").append(id).append("\">");
            }
        }
        Revision rev = wrapping(style.revision);
        if (rev != null && rev.move != null) {
            openRevision(b, rev.move);
        }
        if (rev != null) {
            openRevision(b, rev);
        }
        if (fieldLink(style) && style.revision == null && style.linkCode.length() > 0) {
            // the code as read, with the tracked change inside it
            b.append("<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r>").append(style.linkCode)
                    .append("<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r>");
        } else if (fieldLink(style)) {
            boolean deleted = style.revision != null && style.revision.isDeletion();
            b.append("<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:")
                    .append(deleted ? "delInstrText" : "instrText").append(" xml:space=\"preserve\"> ");
            esc(b, style.linkField);
            b.append(" </w:").append(deleted ? "delInstrText" : "instrText")
                    .append("></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r>");
        }
    }

    private void close(StringBuilder b, TextStyle style) {
        if (fieldLink(style)) {
            b.append("<w:r><w:fldChar w:fldCharType=\"end\"/></w:r>");
        }
        Revision rev = wrapping(style.revision);
        if (rev != null) {
            closeRevision(b, rev);
            if (rev.move != null) {
                closeRevision(b, rev.move);
            }
        }
        if (!fieldLink(style) && style.link != null && style.link.length() > 0) {
            b.append("</w:hyperlink>");
        }
    }

    /// A deleted field's code is delInstrText, as a deleted run's text is delText.
    private static String instrTag(TextStyle style) {
        return style.revision != null && style.revision.isDeletion() ? "delInstrText" : "instrText";
    }

    /// The revision a run is wrapped in: none for a tracked formatting change, which Word
    /// records as a `w:rPrChange` inside the run's properties instead, so the text is never
    /// written as inserted.
    private static Revision wrapping(Revision rev) {
        return rev == null || Revision.PROPERTY_CHANGE.equals(rev.kind) ? null : rev;
    }

    private void closeRevision(StringBuilder b, Revision rev) {
        String tag = revisionTag(rev);
        b.append("</").append(tag).append('>');
        if (rev.isMove()) {
            b.append('<').append(tag).append("RangeEnd w:id=\"").append(moveRange).append("\"/>");
        }
    }

    private void openRevision(StringBuilder b, Revision rev) {
        String tag = revisionTag(rev);
        if (rev.isMove()) {
            // each moved run sits in a range of its own, named as the move was
            moveRange++;
            b.append('<').append(tag).append("RangeStart w:id=\"").append(moveRange)
                    .append("\" w:name=\"");
            esc(b, rev.name.length() > 0 ? rev.name : "move" + revisionId(rev));
            b.append("\"/>");
        }
        b.append('<').append(tag).append(" w:id=\"")
                .append(revisionId(rev)).append('"');
        if (rev.author != null) {
            b.append(" w:author=\"");
            esc(b, rev.author);
            b.append('"');
        }
        if (rev.date != null && rev.date.length() > 0) {
            b.append(" w:date=\"");
            esc(b, rev.date);
            b.append('"');
        }
        b.append('>');
    }

    private static String revisionTag(Revision r) {
        if (Revision.MOVE_FROM.equals(r.kind)) {
            return "w:moveFrom";
        }
        if (Revision.MOVE_TO.equals(r.kind)) {
            return "w:moveTo";
        }
        return r.isDeletion() ? "w:del" : "w:ins";
    }

    /// An empty tracked-change element: its id, author and date.
    private void revisionMark(StringBuilder b, String tag, Revision rev) {
        b.append('<').append(tag).append(" w:id=\"").append(revisionId(rev)).append('"');
        if (rev.author.length() > 0) {
            b.append(" w:author=\"");
            esc(b, rev.author);
            b.append('"');
        }
        if (rev.date.length() > 0) {
            b.append(" w:date=\"");
            esc(b, rev.date);
            b.append('"');
        }
        b.append("/>");
    }

    private String revisionId(Revision r) {
        String id = r.id;
        if (id != null && id.length() > 0 && id.length() < 10) {
            boolean digits = true;
            for (int i = 0; i < id.length(); i++) {
                if (id.charAt(i) < '0' || id.charAt(i) > '9') {
                    digits = false;
                }
            }
            if (digits) {
                return id;
            }
        }
        return String.valueOf(revisionCount++);
    }

    private void run(StringBuilder b, String s, TextStyle style) {
        open(b, style);
        boolean deleted = style.revision != null && style.revision.isDeletion();
        if (style.ruby.length() > 0) {
            ruby(b, s, style);
            close(b, style);
            return;
        }
        b.append("<w:r>");
        runProps(b, style, null);
        int from = 0;
        for (int i = 0; i <= s.length(); i++) {
            char c = i < s.length() ? s.charAt(i) : 0;
            // only a glyph that came from a w:sym is one: private use text typed or read from a
            // w:t (no SYMBOL bit) stays text
            boolean sym = c >= 0xf000 && c <= 0xf0ff && i < s.length() && style.has(TextStyle.SYMBOL);
            if (i == s.length() || c == '\t' || c == '\n' || c == 0xad || c == 0x2011 || sym) {
                if (i > from) {
                    textElement(b, deleted ? "delText" : "t", s.substring(from, i));
                }
                if (sym) {
                    // a symbol font glyph (see DocxReader): Word's own form for it
                    b.append("<w:sym w:font=\"");
                    esc(b, style.font == null ? "Symbol" : style.font);
                    b.append("\" w:char=\"");
                    String hx = Integer.toHexString(c);
                    for (int h = 0; h < hx.length(); h++) {
                        char d = hx.charAt(h);
                        b.append(d >= 'a' && d <= 'f' ? (char) (d - 'a' + 'A') : d);
                    }
                    b.append("\"/>");
                } else if (c == '\t') {
                    b.append("<w:tab/>");
                } else if (c == '\n') {
                    b.append("<w:br/>");
                } else if (c == 0xad) {
                    b.append("<w:softHyphen/>");
                } else if (c == 0x2011) {
                    b.append("<w:noBreakHyphen/>");
                }
                from = i + 1;
            }
        }
        b.append("</w:r>");
        close(b, style);
    }

    /// A run with a phonetic guide, as Word writes one: `w:ruby` with the guide in `w:rt` and
    /// the text in `w:rubyBase`.
    private void ruby(StringBuilder b, String s, TextStyle style) {
        TextStyle guide = DocumentLayout.rubyStyle(style);
        int half = Math.max(2, Math.round(style.size * 2));
        if (style.rubyPr.length() > 0) {
            // the ruby's own properties and guide formatting, while the run is as read
            b.append("<w:r><w:ruby>").append(style.rubyPr).append("<w:rt><w:r>");
            if (style.rubyGuidePr.length() > 0) {
                b.append(style.rubyGuidePr);
            } else {
                runProps(b, guide, null);
            }
            textElement(b, "t", style.ruby);
            b.append("</w:r></w:rt><w:rubyBase><w:r>");
            runProps(b, style.withRuby(null), null);
            textElement(b, "t", s);
            b.append("</w:r></w:rubyBase></w:ruby></w:r>");
            return;
        }
        b.append("<w:r><w:ruby><w:rubyPr><w:rubyAlign w:val=\"center\"/><w:hps w:val=\"")
                .append(Math.max(2, Math.round(guide.size * 2))).append("\"/><w:hpsRaise w:val=\"")
                .append(half).append("\"/><w:hpsBaseText w:val=\"").append(half)
                .append("\"/><w:lid w:val=\"ja-JP\"/></w:rubyPr><w:rt><w:r>");
        runProps(b, guide, null);
        textElement(b, "t", style.ruby);
        b.append("</w:r></w:rt><w:rubyBase><w:r>");
        runProps(b, style.withRuby(null), null);
        textElement(b, "t", s);
        b.append("</w:r></w:rubyBase></w:ruby></w:r>");
    }

    /// A field instruction in its code run: each tab it holds is a `w:tab` between the
    /// instruction's text elements, as the source spelled it.
    private static void instrElement(StringBuilder b, String name, String s) {
        int from = 0;
        for (int tab = s.indexOf('\t'); tab >= 0; tab = s.indexOf('\t', from)) {
            if (tab > from) {
                textElement(b, name, s.substring(from, tab));
            }
            b.append("<w:tab/>");
            from = tab + 1;
        }
        if (from < s.length()) {
            textElement(b, name, s.substring(from));
        }
    }

    private static void textElement(StringBuilder b, String name, String s) {
        b.append("<w:").append(name);
        if (s.length() > 0 && (s.charAt(0) == ' ' || s.charAt(s.length() - 1) == ' '
                || s.indexOf("  ") >= 0)) {
            b.append(" xml:space=\"preserve\"");
        }
        b.append('>');
        esc(b, s);
        b.append("</w:").append(name).append('>');
    }

    /// The children of CT_TblPr in schema order.
    private static final String[] TBLPR_ORDER = {"tblStyle", "tblpPr", "tblOverlap",
        "bidiVisual", "tblStyleRowBandSize", "tblStyleColBandSize", "tblW", "jc",
        "tblCellSpacing", "tblInd", "tblBorders", "shd", "tblLayout", "tblCellMar", "tblLook",
        "tblCaption", "tblDescription", "tblPrChange"};

    /// The children of CT_PPr in schema order.
    private static final String[] PPR_ORDER = {"pStyle", "keepNext", "keepLines",
        "pageBreakBefore", "framePr", "widowControl", "numPr", "suppressLineNumbers", "pBdr",
        "shd", "tabs", "suppressAutoHyphens", "kinsoku", "wordWrap", "overflowPunct",
        "topLinePunct", "autoSpaceDE", "autoSpaceDN", "bidi", "adjustRightInd", "snapToGrid",
        "spacing", "ind", "contextualSpacing", "mirrorIndents", "suppressOverlap", "jc",
        "textDirection", "textAlignment", "textboxTightWrap", "outlineLvl", "divId", "cnfStyle",
        "rPr", "sectPr", "pPrChange"};

    /// A carried docDefaults element stating `lang` as its run default language: the
    /// read `w:lang` reconciled, or one added to its run properties when it had none.
    static String defaultsWithLanguage(String defaults, String lang) {
        if (defaults.indexOf("<w:lang ") >= 0) {
            return languageReconciled(defaults, lang);
        }
        if (lang.length() == 0) {
            return defaults;
        }
        StringBuilder l = new StringBuilder("<w:lang w:val=\"");
        esc(l, lang);
        l.append("\"/>");
        int end = defaults.indexOf("</w:rPr>");
        if (end >= 0) {
            return defaults.substring(0, end) + l + defaults.substring(end);
        }
        int dd = defaults.indexOf('>');
        if (dd < 0 || defaults.indexOf("<w:rPrDefault") >= 0) {
            return defaults;
        }
        return defaults.substring(0, dd + 1) + "<w:rPrDefault><w:rPr>" + l + "</w:rPr></w:rPrDefault>"
                + defaults.substring(dd + 1);
    }

    /// Carried run markup whose `w:lang` states the model's language: a run given another
    /// language after it was read writes that one, while the element's East Asian and complex
    /// script languages, which the model does not hold, stay as read. An unchanged run comes
    /// back as it was.
    static String languageReconciled(String markup, String lang) {
        int at = markup.indexOf("<w:lang ");
        if (at < 0) {
            return markup;
        }
        int end = markup.indexOf('>', at);
        if (end < 0) {
            return markup;
        }
        String old = DocxReader.wordLanguage(markup);
        if (lang.equals(old == null ? "" : old)) {
            return markup;
        }
        String tag = markup.substring(at, end + 1);
        int v = tag.indexOf(" w:val=\"");
        if (v >= 0) {
            int q = tag.indexOf('"', v + 8);
            tag = q < 0 ? tag : tag.substring(0, v) + tag.substring(q + 1);
        }
        if (lang.length() > 0) {
            StringBuilder l = new StringBuilder(" w:val=\"");
            esc(l, lang);
            l.append('"');
            tag = "<w:lang" + l + tag.substring(7);
        }
        String rest = markup.substring(0, at) + markup.substring(end + 1);
        // a lang left with no attribute says nothing
        boolean empty = tag.indexOf('=') < 0;
        return empty ? rest : markup.substring(0, at) + tag + markup.substring(end + 1);
    }

    /// The children of CT_RPr in schema order, which a reader may insist on.
    private static final String[] RPR_ORDER = {"rStyle", "rFonts", "b", "bCs", "i", "iCs",
        "caps", "smallCaps", "strike", "dstrike", "outline", "shadow", "emboss", "imprint",
        "noProof", "snapToGrid", "vanish", "webHidden", "color", "spacing", "w", "kern",
        "position", "sz", "szCs", "highlight", "u", "effect", "bdr", "shd", "fitText",
        "vertAlign", "rtl", "cs", "em", "lang", "eastAsianLayout", "specVanish", "oMath"};

    /// The top-level elements of `xml` sorted, stably, by the place of their local name in
    /// `order`; a name not listed goes last.
    static String schemaOrder(String xml, String[] order) {
        List<String> parts = new ArrayList<String>();
        List<Integer> ranks = new ArrayList<Integer>();
        int depth = 0;
        int start = -1;
        int n = xml.length();
        for (int i = xml.indexOf('<'); i >= 0 && i < n; i = xml.indexOf('<', i + 1)) {
            int gt = xml.indexOf('>', i);
            if (gt < 0) {
                return xml;
            }
            boolean close = xml.charAt(i + 1) == '/';
            boolean empty = xml.charAt(gt - 1) == '/';
            if (!close && depth == 0) {
                start = i;
            }
            if (close) {
                depth--;
            } else if (!empty) {
                depth++;
            }
            if (depth == 0 && start >= 0) {
                String part = xml.substring(start, gt + 1);
                int e = start + 1;
                while (e < n && xml.charAt(e) != ' ' && xml.charAt(e) != '/' && xml.charAt(e) != '>') {
                    e++;
                }
                String q = xml.substring(start + 1, e);
                String local = q.substring(q.indexOf(':') + 1);
                int rank = order.length;
                // an extension element (w14:shadow) is not the w: one of its local name: it
                // goes after every main namespace element, as the schema's extension point
                boolean ext = q.indexOf(':') >= 0 && !q.startsWith("w:");
                for (int k = 0; k < order.length && !ext; k++) {
                    if (order[k].equals(local)) {
                        rank = k;
                        break;
                    }
                }
                int at = ranks.size();
                while (at > 0 && ranks.get(at - 1).intValue() > rank) {
                    at--;
                }
                parts.add(at, part);
                ranks.add(at, Integer.valueOf(rank));
                start = -1;
            }
            i = gt;
        }
        StringBuilder r = new StringBuilder(xml.length());
        for (String part : parts) {
            r.append(part);
        }
        return r.toString();
    }

    /// The start of a character style reference the reader carries in a run's source markup
    /// when the model folds that style into the run's formatting (see DocxReader.run).
    static final String RSTYLE_OPEN = "<w:rStyle w:val=\"";

    private void runProps(StringBuilder b, TextStyle s, String charStyle) {
        b.append("<w:rPr>");
        int inner = b.length();
        if (charStyle != null) {
            b.append("<w:rStyle w:val=\"").append(charStyle).append("\"/>");
        } else if (s.charStyle.length() > 0) {
            b.append("<w:rStyle w:val=\"");
            esc(b, styleId(s.charStyle));
            b.append("\"/>");
        }
        String font = s.font;
        if ("Serif".equals(font)) {
            font = "Times New Roman";
        } else if ("SansSerif".equals(font)) {
            font = "Arial";
        } else if ("Monospace".equals(font)) {
            font = "Courier New";
        }
        b.append("<w:rFonts w:ascii=\"");
        esc(b, font);
        b.append("\" w:hAnsi=\"");
        esc(b, font);
        b.append("\" w:cs=\"");
        esc(b, font);
        b.append("\"/>");
        b.append(s.bold ? "<w:b/>" : "<w:b w:val=\"0\"/>");
        b.append(s.italic ? "<w:i/>" : "<w:i w:val=\"0\"/>");
        effects(b, s, 0, 2);
        if (s.strike) {
            b.append(s.has(TextStyle.DOUBLE_STRIKE) ? "<w:dstrike/>" : "<w:strike/>");
        }
        effects(b, s, 2, EFFECT_NAMES.length);
        b.append("<w:color w:val=\"").append(Ids.hex(s.color)).append('"');
        themeAttrs(b, s.themeColor, "w:themeColor", "w:themeTint", "w:themeShade");
        b.append("/>");
        spacing(b, s);
        b.append("<w:sz w:val=\"").append(Math.max(2, Math.round(s.size * 2))).append("\"/>");
        if (s.background != TextStyle.NO_BACKGROUND && s.highlight.length() > 0) {
            b.append("<w:highlight w:val=\"");
            esc(b, s.highlight);
            b.append("\"/>");
        } else if (s.background != TextStyle.NO_BACKGROUND) {
            b.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"").append(Ids.hex(s.background))
                    .append('"');
            themeAttrs(b, s.themeFill, "w:themeFill", "w:themeFillTint", "w:themeFillShade");
            b.append("/>");
        }
        if (s.underline) {
            b.append(s.has(TextStyle.DOUBLE_UNDERLINE) ? "<w:u w:val=\"double\"/>"
                    : "<w:u w:val=\"single\"/>");
        } else {
            // stated either way, as bold and italic are: an underlining character style (a
            // Hyperlink) would otherwise draw the line under a run that turned it off
            b.append("<w:u w:val=\"none\"/>");
        }
        if (TextStyle.SUPERSCRIPT.equals(s.script) || TextStyle.SUBSCRIPT.equals(s.script)) {
            b.append("<w:vertAlign w:val=\"").append(s.script).append("\"/>");
        }
        if (s.enclose != TextStyle.ENCLOSE_NONE) {
            // the enclosure is kept as the bracket of an East Asian layout without combining
            b.append("<w:eastAsianLayout w:id=\"1\" w:combineBrackets=\"")
                    .append(s.enclose == TextStyle.ENCLOSE_CIRCLE ? "round" : "square")
                    .append("\"/>");
        }
        String lang = s.getLanguage();
        if (lang.length() > 0 && s.markup.indexOf("<w:lang ") < 0) {
            // ODF's "zxx" (no language) has no Word equivalent beyond the tag itself
            StringBuilder l = new StringBuilder("<w:lang w:val=\"");
            esc(l, lang);
            l.append("\"/>");
            String sorted = schemaOrder(b.substring(inner) + l, RPR_ORDER);
            b.setLength(inner);
            b.append(sorted);
        }
        if (s.markup.length() > 0) {
            String carried = languageReconciled(s.markup, lang);
            int rs = carried.indexOf(RSTYLE_OPEN);
            if (rs >= 0 && s.charStyle.length() > 0) {
                // restyled after it was read: its own rStyle is already written above
                int end = carried.indexOf("/>", rs);
                carried = carried.substring(0, rs) + carried.substring(end + 2);
            }
            String sorted = schemaOrder(b.substring(inner) + carried, RPR_ORDER);
            b.setLength(inner);
            b.append(sorted);
        }
        // the run's tracked formatting change, the schema's last child
        b.append(s.formatChange);
        if (s.formatChange.length() == 0 && s.revision != null
                && Revision.PROPERTY_CHANGE.equals(s.revision.kind)) {
            // a formatting change whose earlier properties the model does not hold (one read
            // from OpenDocument): the record with empty properties
            revisionMark(b, "w:rPrChange", s.revision);
            b.setLength(b.length() - 2);
            b.append("><w:rPr/></w:rPrChange>");
        }
        b.append("</w:rPr>");
    }

    private static final String[] EFFECT_NAMES = {"caps", "smallCaps", "outline", "shadow",
        "emboss", "imprint", "vanish"};
    private static final int[] EFFECT_BITS = {TextStyle.ALL_CAPS, TextStyle.SMALL_CAPS,
        TextStyle.OUTLINE, TextStyle.SHADOW, TextStyle.EMBOSS, TextStyle.ENGRAVE, TextStyle.HIDDEN};

    /// The character effects in the order the schema lists them: caps, smallCaps, (strike),
    /// outline, shadow, emboss, imprint, vanish, then spacing, w and position after the color.
    private static void effects(StringBuilder b, TextStyle s, int from, int to) {
        for (int i = from; i < to; i++) {
            if (s.has(EFFECT_BITS[i])) {
                b.append("<w:").append(EFFECT_NAMES[i]).append("/>");
            }
        }
    }

    private static void spacing(StringBuilder b, TextStyle s) {
        if (s.spacing != 0) {
            b.append("<w:spacing w:val=\"").append(Math.round(s.spacing * 20)).append("\"/>");
        }
        if (s.scale != 100) {
            b.append("<w:w w:val=\"").append(s.scale).append("\"/>");
        }
        if (s.position != 0) {
            b.append("<w:position w:val=\"").append(Math.round(s.position * 2)).append("\"/>");
        }
    }

    /// The Word extension namespaces declared on a part's root when its markup uses them:
    /// prefix, then URI. Each one used is also listed in the root's `mc:Ignorable`, as Word
    /// requires: a consumer older than the extension then skips it rather than rejecting the
    /// part, which it does for an unknown namespace that is not ignorable -- also when the
    /// declaration sits on the element itself.
    private static final String[] EXTENSION_NS = {
        "w14", "http://schemas.microsoft.com/office/word/2010/wordml",
        "w15", "http://schemas.microsoft.com/office/word/2012/wordml",
        "w16", "http://schemas.microsoft.com/office/word/2018/wordml",
        "w16se", "http://schemas.microsoft.com/office/word/2015/wordml/symex",
        "w16cid", "http://schemas.microsoft.com/office/word/2016/wordml/cid",
        "w16cex", "http://schemas.microsoft.com/office/word/2018/wordml/cex",
        "w16sdtdh", "http://schemas.microsoft.com/office/word/2020/wordml/sdtdatahash",
        "w16du", "http://schemas.microsoft.com/office/word/2023/wordml/word16du",
        "wp14", "http://schemas.microsoft.com/office/word/2010/wordprocessingDrawing",
    };

    /// `part` with every Word extension namespace its markup uses declared on its root and
    /// listed in the root's `mc:Ignorable` (extending one already there); unchanged when it
    /// uses none, or all are already declared and ignorable.
    static String declareExtensions(String part) {
        int lt = part.indexOf('<');
        while (lt >= 0 && lt + 1 < part.length()
                && (part.charAt(lt + 1) == '?' || part.charAt(lt + 1) == '!')) {
            lt = part.indexOf('<', lt + 1);
        }
        if (lt < 0) {
            return part;
        }
        int gt = part.indexOf('>', lt);
        if (gt < 0) {
            return part;
        }
        int end = part.charAt(gt - 1) == '/' ? gt - 1 : gt;
        String tag = part.substring(lt, end);
        String ignorable = null;
        int ig = tag.indexOf(" mc:Ignorable=\"");
        int igEnd = -1;
        if (ig >= 0) {
            igEnd = tag.indexOf('"', ig + 15);
            if (igEnd < 0) {
                return part;
            }
            ignorable = tag.substring(ig + 15, igEnd);
        }
        StringBuilder decl = new StringBuilder();
        StringBuilder ign = new StringBuilder(ignorable == null ? "" : ignorable);
        for (int i = 0; i < EXTENSION_NS.length; i += 2) {
            String pfx = EXTENSION_NS[i];
            if (part.indexOf("<" + pfx + ":", end) < 0 && part.indexOf(" " + pfx + ":", end) < 0
                    && tag.indexOf(" " + pfx + ":") < 0) {
                continue;
            }
            if (tag.indexOf(" xmlns:" + pfx + "=") < 0) {
                decl.append(" xmlns:").append(pfx).append("=\"").append(EXTENSION_NS[i + 1])
                        .append('"');
            }
            if ((" " + ign + " ").indexOf(" " + pfx + " ") < 0) {
                if (ign.length() > 0) {
                    ign.append(' ');
                }
                ign.append(pfx);
            }
        }
        String newIgn = ign.toString();
        if (decl.length() == 0 && (ignorable == null ? newIgn.length() == 0
                : newIgn.equals(ignorable))) {
            return part;
        }
        String head = tag;
        if (ignorable != null) {
            head = tag.substring(0, ig) + tag.substring(igEnd + 1);
        }
        if (newIgn.length() > 0) {
            if (head.indexOf(" xmlns:mc=") < 0) {
                decl.append(" xmlns:mc=\"http://schemas.openxmlformats.org/markup-compatibility/2006\"");
            }
            decl.append(" mc:Ignorable=\"").append(newIgn).append('"');
        }
        return part.substring(0, lt) + head + decl + part.substring(end);
    }


    private static void val(StringBuilder b, String element, String value) {
        b.append('<').append(element).append(" w:val=\"");
        esc(b, value);
        b.append("\"/>");
    }

    /// A run-level w:sdt; a repeating section holds one w15:repeatingSectionItem per item.
    private void contentControl(StringBuilder b, ContentControl c, TextStyle style) {
        TextStyle plain = style.withLink(null);
        open(b, plain);
        String kept = c.sourceMarkup();
        String content = kept == null ? null : c.sourceContentMarkup();
        if (content != null) {
            // unedited: the content as read, its runs' formatting with it
            b.append("<w:sdt>").append(kept).append(content).append("</w:sdt>");
            close(b, plain);
            return;
        }
        if (kept != null) {
            b.append("<w:sdt>").append(kept).append("<w:sdtContent>");
            contentControlBody(b, c, style);
            return;
        }
        b.append("<w:sdt><w:sdtPr>");
        if (c.title.length() > 0) {
            val(b, "w:alias", c.title);
        }
        if (c.tag.length() > 0) {
            val(b, "w:tag", c.tag);
        }
        if (c.lockContent || c.lockControl) {
            val(b, "w:lock", c.lockContent && c.lockControl ? "sdtContentLocked"
                    : c.lockContent ? "contentLocked" : "sdtLocked");
        }
        boolean placeholder = c.isShowingPlaceholder();
        if (placeholder) {
            b.append("<w:showingPlcHdr/>");
        }
        switch (c.type) {
            case ContentControl.PLAIN_TEXT:
                b.append("<w:text/>");
                break;
            case ContentControl.PICTURE:
                b.append("<w:picture/>");
                break;
            case ContentControl.BUILDING_BLOCK:
                b.append("<w:docPartObj>");
                if (c.gallery.length() > 0) {
                    val(b, "w:docPartGallery", c.gallery);
                }
                b.append("</w:docPartObj>");
                break;
            case ContentControl.CHECK_BOX:
                b.append("<w14:checkbox").append("><w14:checked w14:val=\"")
                        .append(c.checked ? '1' : '0').append("\"/><w14:checkedState w14:val=\"2612\""
                        + " w14:font=\"MS Gothic\"/><w14:uncheckedState w14:val=\"2610\""
                        + " w14:font=\"MS Gothic\"/></w14:checkbox>");
                break;
            case ContentControl.COMBO_BOX:
            case ContentControl.DROP_DOWN:
                String el = c.type == ContentControl.COMBO_BOX ? "w:comboBox" : "w:dropDownList";
                b.append('<').append(el).append('>');
                for (int i = 0; i < c.itemCount(); i++) {
                    b.append("<w:listItem w:displayText=\"");
                    esc(b, c.item(i));
                    b.append("\" w:value=\"");
                    esc(b, c.item(i));
                    b.append("\"/>");
                }
                b.append("</").append(el).append('>');
                break;
            case ContentControl.DATE:
                b.append("<w:date>");
                val(b, "w:dateFormat", c.dateFormat);
                b.append("<w:calendar w:val=\"gregorian\"/></w:date>");
                break;
            case ContentControl.REPEATING_SECTION:
                b.append("<w15:repeatingSection").append("/>");
                break;
            default:
                b.append("<w:richText/>");
                break;
        }
        b.append("</w:sdtPr><w:sdtContent>");
        contentControlBody(b, c, style);
    }

    /// The content of a run-level w:sdt and its close, after the opening w:sdtContent.
    private void contentControlBody(StringBuilder b, ContentControl c, TextStyle style) {
        TextStyle plain = style.withLink(null);
        boolean placeholder = c.isShowingPlaceholder();
        if (c.type == ContentControl.REPEATING_SECTION) {
            for (int i = 0; i < c.itemCount(); i++) {
                b.append("<w:sdt><w:sdtPr><w15:repeatingSectionItem")
                        .append("/></w:sdtPr><w:sdtContent>");
                run(b, c.item(i), plain);
                b.append("</w:sdtContent></w:sdt>");
            }
        } else if (c.type == ContentControl.CHECK_BOX) {
            run(b, c.checked ? "\u2612" : "\u2610", plain);
        } else {
            run(b, placeholder ? c.placeholder : c.text, plain);
        }
        b.append("</w:sdtContent></w:sdt>");
        close(b, plain);
    }

    /// Adds to `ok` every mark of a field whose code runs over two paragraphs (see
    /// [FieldMark.Span]) that is still where it was read in `blocks`: the begin mark last in its
    /// paragraph, the code continuation first in the next one, and the end mark after it. An
    /// edit that moved, removed or copied any of them leaves the whole span out, so the field
    /// falls back to the result text the paragraphs show.
    ///
    /// #### Parameters
    ///
    /// - `blocks`: the body's top-level blocks
    ///
    /// - `ok`: receives the marks that are written
    static void spanMarks(List<Block> blocks, Set<FieldMark> ok) {
        Map<FieldMark.Span, List<int[]>> where = new HashMap<FieldMark.Span, List<int[]>>();
        Map<FieldMark.Span, List<FieldMark>> marks = new HashMap<FieldMark.Span, List<FieldMark>>();
        for (int i = 0; i < blocks.size(); i++) {
            Block blk = blocks.get(i);
            if (!(blk instanceof Paragraph)) {
                continue;
            }
            RichText t = ((Paragraph) blk).text;
            int offset = 0;
            for (int r = 0; r < t.runCount(); r++) {
                Inline o = t.runObject(r);
                int len = t.runText(r).length();
                if (o instanceof FieldMark && ((FieldMark) o).span != null) {
                    FieldMark m = (FieldMark) o;
                    List<int[]> w = where.get(m.span);
                    if (w == null) {
                        w = new ArrayList<int[]>();
                        where.put(m.span, w);
                        marks.put(m.span, new ArrayList<FieldMark>());
                    }
                    w.add(new int[] {i, offset, t.length() - offset - len});
                    marks.get(m.span).add(m);
                }
                offset += len;
            }
        }
        for (Map.Entry<FieldMark.Span, List<int[]>> e : where.entrySet()) {
            List<int[]> w = e.getValue();
            List<FieldMark> m = marks.get(e.getKey());
            int count = e.getKey().count;
            boolean good = count >= 2 && w.size() == count;
            for (int k = 0; good && k < count; k++) {
                good = m.get(k).spanIndex == k;
            }
            // the begin ends its paragraph and the code goes on at the start of the next
            good = good && w.get(0)[2] == 0 && w.get(1)[0] == w.get(0)[0] + 1 && w.get(1)[1] == 0;
            if (good && count == 3) {
                good = w.get(2)[0] > w.get(1)[0] || w.get(2)[1] > w.get(1)[1];
            }
            if (good) {
                ok.addAll(m);
            }
        }
    }

    private void inlineObject(StringBuilder b, Inline o, TextStyle style) {
        if (o instanceof Equation) {
            // m:oMath is a sibling of w:r inside the paragraph, never inside a run
            Equation eq = (Equation) o;
            if (eq.ommlXml != null) {
                b.append(eq.ommlXml);
            } else {
                MathXml.omml(b, eq);
            }
        } else if (o instanceof ContentControl) {
            contentControl(b, (ContentControl) o, style);
        } else if (o instanceof FieldMark) {
            FieldMark m = (FieldMark) o;
            if (m.span != null && !spanMarks.contains(m)) {
                return;
            }
            if (m.span != null && !m.isBegin() && m.docxXml != null) {
                b.append(m.docxXml);
                return;
            }
            open(b, style.withLink(null));
            b.append("<w:r>");
            runProps(b, style, null);
            if (m.isBegin()) {
                b.append("<w:fldChar w:fldCharType=\"begin\"");
                if (m.locked) {
                    b.append(" w:fldLock=\"1\"");
                }
                if (m.formData != null) {
                    b.append('>').append(m.formData).append("</w:fldChar></w:r>");
                } else {
                    b.append("/></w:r>");
                }
                if (m.docxXml != null) {
                    // a code that runs on into the next paragraph: its runs as read, with
                    // no separator here
                    b.append(m.docxXml);
                    close(b, style.withLink(null));
                    return;
                }
                b.append("<w:r>");
                runProps(b, style, null);
                instrElement(b, instrTag(style), " " + m.instruction + " ");
                b.append("</w:r><w:r>");
                runProps(b, style, null);
                b.append("<w:fldChar w:fldCharType=\"separate\"/></w:r>");
            } else {
                b.append("<w:fldChar w:fldCharType=\"end\"/></w:r>");
            }
            close(b, style.withLink(null));
        } else if (o instanceof Field && "alphabetical-index-mark-end".equals(((Field) o).odfElement)) {
            // the end of an OpenDocument index range: Word's XE field at its start is the entry
            return;
        } else if (o instanceof Field && ((Field) o).docxSimple && !((Field) o).showCode
                && ((Field) o).docxFormData == null) {
            // read as a simple field: written as one, with the model's instruction and result
            Field f = (Field) o;
            open(b, style.withLink(null));
            b.append("<w:fldSimple w:instr=\"");
            esc(b, f.instruction);
            b.append('"');
            if (f.locked) {
                b.append(" w:fldLock=\"1\"");
            }
            b.append("><w:r>");
            runProps(b, style.withLink(null), null);
            textElement(b, "t", f.result == null ? "" : f.result);
            b.append("</w:r></w:fldSimple>");
            close(b, style.withLink(null));
        } else if (o instanceof Field) {
            Field f = (Field) o;
            open(b, style.withLink(null));
            b.append("<w:r>");
            // the code runs keep their own formatting while the instruction is the one read
            TextStyle code = f.docxCodeStyle != null ? f.docxCodeStyle : style;
            runProps(b, code, null);
            b.append("<w:fldChar w:fldCharType=\"begin\"");
            if (f.locked) {
                b.append(" w:fldLock=\"1\"");
            }
            if (f.docxFormData != null) {
                b.append('>').append(f.docxFormData).append("</w:fldChar></w:r><w:r>");
            } else {
                b.append("/></w:r><w:r>");
            }
            runProps(b, code, null);
            instrElement(b, instrTag(style), " " + f.instruction + " ");
            b.append("</w:r><w:r>");
            runProps(b, code, null);
            b.append("<w:fldChar w:fldCharType=\"separate\"/></w:r>");
            close(b, style.withLink(null));
            RichText styled = f.styledResult();
            if (styled == null) {
                run(b, f.result == null ? "" : f.result, style);
            } else {
                for (int i = 0; i < styled.runCount(); i++) {
                    run(b, styled.runText(i), styled.runStyle(i));
                }
            }
            open(b, style.withLink(null));
            b.append("<w:r>");
            runProps(b, style, null);
            b.append("<w:fldChar w:fldCharType=\"end\"/></w:r>");
            close(b, style.withLink(null));
        } else if (o instanceof Note) {
            Note n = (Note) o;
            boolean foot = !Note.ENDNOTE.equals(n.kind);
            int id = foot ? ++footnoteCount : ++endnoteCount;
            StringBuilder target = foot ? footnotes : endnotes;
            String element = foot ? "footnote" : "endnote";
            target.append("<w:").append(element).append(" w:id=\"").append(id).append("\">");
            if (n.blocks.isEmpty()) {
                target.append("<w:p/>");
            } else {
                blocks(target, n.blocks);
            }
            target.append("</w:").append(element).append('>');
            open(b, style);
            b.append("<w:r>");
            runProps(b, style, null);
            b.append("<w:").append(element).append("Reference w:id=\"").append(id).append('"');
            boolean custom = n.mark != null && n.mark.length() > 0;
            if (custom) {
                b.append(" w:customMarkFollows=\"1\"/>");
                textElement(b, "t", n.mark);
            } else {
                b.append("/>");
            }
            b.append("</w:r>");
            close(b, style);
        } else if (o instanceof Picture) {
            open(b, style);
            b.append("<w:r>");
            runProps(b, style, null);
            drawingLink = style.link;
            drawing(b, (Picture) o);
            drawingLink = null;
            b.append("</w:r>");
            close(b, style);
        } else if (o instanceof TextBreak) {
            open(b, style);
            b.append("<w:r>");
            runProps(b, style, null);
            b.append("<w:br w:type=\"").append(((TextBreak) o).kind).append("\"/></w:r>");
            close(b, style);
        } else if (o instanceof PositionalTab) {
            PositionalTab t = (PositionalTab) o;
            open(b, style);
            b.append("<w:r>");
            runProps(b, style, null);
            b.append("<w:ptab w:relativeTo=\"");
            esc(b, t.relativeTo);
            b.append("\" w:alignment=\"");
            esc(b, t.alignment);
            b.append("\" w:leader=\"");
            esc(b, t.leader);
            b.append("\"/></w:r>");
            close(b, style);
        } else if (o instanceof EmbeddedComponent) {
            Picture p = ((EmbeddedComponent) o).toPicture("component");
            if (p != null) {
                inlineObject(b, p, style);
            }
        }
    }

    // linked pictures written, naming their relationships
    private int linkedCount;

    private void drawing(StringBuilder b, Picture p) {
        if (p.runXml != null) {
            // unedited since it was read: the source's own markup, choice and fallback both
            b.append(p.runXml);
            return;
        }
        if (p.shape != null) {
            shapeDrawing(b, p);
            return;
        }
        String id;
        if (p.isLinked()) {
            // a linked picture has no bytes to embed: Word links it (r:link to an external
            // image), showing its frame where the target cannot be loaded
            id = "rIdL" + ++linkedCount;
            rels.add(new String[] {id, "image", p.source, "1"});
        } else {
            String ext = "image/png".equals(p.mimeType) ? "png" : "image/jpeg".equals(p.mimeType)
                    ? "jpeg" : "image/gif".equals(p.mimeType) ? "gif" : "bin";
            id = "rIdM" + mediaData.size();
            String name = "media/image" + mediaData.size() + "." + ext;
            media.put(id, name);
            mediaData.add(p.data());
            rels.add(new String[] {id, "image", name, ""});
        }
        long cx = Math.round(p.width * 12700.0);
        long cy = Math.round(p.height * 12700.0);
        int n = ++drawingCount;
        if (p.isFloating()) {
            long d = Math.round(p.distance * 12700.0);
            b.append("<w:drawing><wp:anchor distT=\"0\" distB=\"").append(d).append("\" distL=\"")
                    .append(d).append("\" distR=\"").append(d).append("\" simplePos=\"0\" ")
                    .append("relativeHeight=\"").append(n).append("\" behindDoc=\"")
                    .append(Picture.BEHIND.equals(p.wrap) ? 1 : 0).append("\" locked=\"0\" ")
                    .append("layoutInCell=\"1\" allowOverlap=\"1\"><wp:simplePos x=\"0\" y=\"0\"/>")
                    .append("<wp:positionH relativeFrom=\"column\">").append(positionH(p))
                    .append("</wp:positionH><wp:positionV relativeFrom=\"paragraph\">")
                    .append("<wp:posOffset>").append(Math.round(p.offsetY * 12700.0))
                    .append("</wp:posOffset></wp:positionV><wp:extent cx=\"").append(cx)
                    .append("\" cy=\"").append(cy).append("\"/>").append(effectExtent(p));
            if (Picture.SQUARE.equals(p.wrap)) {
                b.append("<wp:wrapSquare wrapText=\"bothSides\"/>");
            } else if (Picture.TOP_BOTTOM.equals(p.wrap)) {
                b.append("<wp:wrapTopAndBottom/>");
            } else {
                b.append("<wp:wrapNone/>");
            }
            b.append("<wp:docPr id=\"");
        } else {
            b.append("<w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">")
                    .append("<wp:extent cx=\"").append(cx).append("\" cy=\"").append(cy)
                    .append("\"/>").append(effectExtent(p)).append("<wp:docPr id=\"");
        }
        b.append(n).append("\" name=\"Picture ").append(n)
                .append("\" descr=\"");
        esc(b, p.description);
        b.append("\"/>").append(frameLocks(p)).append("<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/")
                .append("drawingml/2006/picture\"><pic:pic><pic:nvPicPr><pic:cNvPr id=\"")
                .append(n).append("\" name=\"Picture ").append(n)
                .append("\"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip ")
                .append(p.isLinked() ? "r:link" : "r:embed").append("=\"").append(id).append('"');
        PictureFormatXml.docxBlip(b, p.format);
        b.append("<a:stretch><a:fillRect/></a:stretch></pic:blipFill>")
                .append("<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"").append(cx)
                .append("\" cy=\"").append(cy).append("\"/></a:xfrm><a:prstGeom prst=\"rect\">")
                .append("<a:avLst/></a:prstGeom>");
        PictureFormatXml.docxShapeProperties(b, p.format);
        b.append("</pic:spPr></pic:pic></a:graphicData></a:graphic>")
                .append(p.isFloating() ? "</wp:anchor></w:drawing>" : "</wp:inline></w:drawing>");
    }

    // the wp:anchor or wp:inline opening of a drawing, up to and including the docPr
    private void drawingStart(StringBuilder b, Picture p, int n, long cx, long cy, String kind) {
        if (p.isFloating()) {
            long d = Math.round(p.distance * 12700.0);
            b.append("<w:drawing><wp:anchor distT=\"0\" distB=\"").append(d).append("\" distL=\"")
                    .append(d).append("\" distR=\"").append(d).append("\" simplePos=\"0\" ")
                    .append("relativeHeight=\"").append(n).append("\" behindDoc=\"")
                    .append(Picture.BEHIND.equals(p.wrap) ? 1 : 0).append("\" locked=\"0\" ")
                    .append("layoutInCell=\"1\" allowOverlap=\"1\"><wp:simplePos x=\"0\" y=\"0\"/>")
                    .append("<wp:positionH relativeFrom=\"column\">").append(positionH(p))
                    .append("</wp:positionH><wp:positionV relativeFrom=\"paragraph\">")
                    .append("<wp:posOffset>").append(Math.round(p.offsetY * 12700.0))
                    .append("</wp:posOffset></wp:positionV><wp:extent cx=\"").append(cx)
                    .append("\" cy=\"").append(cy).append("\"/>").append(effectExtent(p));
            if (Picture.SQUARE.equals(p.wrap)) {
                b.append("<wp:wrapSquare wrapText=\"bothSides\"/>");
            } else if (Picture.TOP_BOTTOM.equals(p.wrap)) {
                b.append("<wp:wrapTopAndBottom/>");
            } else {
                b.append("<wp:wrapNone/>");
            }
        } else {
            b.append("<w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">")
                    .append("<wp:extent cx=\"").append(cx).append("\" cy=\"").append(cy).append("\"/>")
                    .append(effectExtent(p));
        }
        b.append("<wp:docPr id=\"").append(n).append("\" name=\"").append(kind).append(' ').append(n)
                .append("\" descr=\"");
        esc(b, p.description);
        if (drawingLink != null && drawingLink.length() > 0 && !drawingLink.startsWith("#")) {
            // the shape's own hyperlink, which is how Word records a linked drawing; the
            // w:hyperlink around the run carries it for readers that look only there
            String id = "rIdL" + rels.size();
            rels.add(new String[] {id, "hyperlink", drawingLink, "1"});
            b.append("\"><a:hlinkClick xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/")
                    .append("main\" r:id=\"").append(id).append("\"/></wp:docPr>");
        } else {
            b.append("\"/>");
        }
        b.append(frameLocks(p));
    }

    /// What Word writes after a drawing's properties: no effect extent, the aspect locked.
    private static final String FRAME_LOCKS = "<wp:cNvGraphicFramePr><a:graphicFrameLocks "
            + "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" "
            + "noChangeAspect=\"1\"/></wp:cNvGraphicFramePr>";

    // the source's own values when the picture was read and not edited since; Word's
    // defaults otherwise
    private static String effectExtent(Picture p) {
        return p.effectExtentXml != null ? p.effectExtentXml : NO_EFFECT_EXTENT;
    }

    private static String frameLocks(Picture p) {
        return p.frameLocksXml != null ? p.frameLocksXml : FRAME_LOCKS;
    }

    private static final String NO_EFFECT_EXTENT = "<wp:effectExtent l=\"0\" t=\"0\" r=\"0\" b=\"0\"/>";

    // the hyperlink of the run whose drawing is being written, or null
    private String drawingLink;

    private static void solid(StringBuilder b, int color) {
        if (color < 0) {
            b.append("<a:noFill/>");
        } else {
            b.append("<a:solidFill><a:srgbClr val=\"").append(DrawingShape.hex(color))
                    .append("\"/></a:solidFill>");
        }
    }

    // a shape or text box: a wps:wsp, its text in a w:txbxContent
    private void shapeDrawing(StringBuilder b, Picture p) {
        DrawingShape s = p.shape;
        long cx = Math.round(p.width * 12700.0);
        long cy = Math.round(p.height * 12700.0);
        int n = ++drawingCount;
        drawingStart(b, p, n, cx, cy, s.textBox ? "Text Box" : "Shape");
        if (s.graphic != null && s.graphic.isSmartArt() && s.rotation == 0) {
            smartArt(b, p, s.graphic);
            return;
        }
        // A Word chart is a c:chart reference inside wp:inline / wp:anchor and nothing else:
        // neither drawing element takes a rotation, the chart's graphicData has no a:xfrm to
        // carry one, and Word offers no rotation for a chart. Nor has a chart part a place for
        // shape text. So a rotated chart, or one with text, stays the drawn group below (its
        // first shape carries the editable chart, which this reader takes back): dropping the
        // rotation or the text to get a chart part would lose what the user made.
        if (s.graphic != null && s.graphic.isChart() && s.rotation == 0
                && (s.text == null || s.text.length() == 0) && chart(b, p, s.graphic)) {
            return;
        }
        if (s.graphic != null) {
            // SmartArt, a chart or ink: a group whose first shape carries the editable source
            // (and is what this reader takes back), followed by the shapes the painter draws,
            // so Word and LibreOffice show the content instead of an empty box
            b.append("<a:graphic><a:graphicData uri=\"http://schemas.microsoft.com/office/word/")
                    .append("2010/wordprocessingGroup\"><wpg:wgp><wpg:cNvGrpSpPr/><wpg:grpSpPr>")
                    .append("<a:xfrm");
            if (s.rotation != 0) {
                b.append(" rot=\"").append(s.rotation * 60000L).append('"');
            }
            b.append("><a:off x=\"0\" y=\"0\"/><a:ext cx=\"").append(cx).append("\" cy=\"")
                    .append(cy).append("\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"").append(cx)
                    .append("\" cy=\"").append(cy).append("\"/></a:xfrm></wpg:grpSpPr>");
            shapeBody(b, s, cx, cy, n * 1000, false);
            int k = 1;
            for (DrawingGraphic.Mark m : s.graphic.marks(p.width, p.height, 1)) {
                markShape(b, m, n * 1000 + k);
                k++;
            }
            b.append("</wpg:wgp></a:graphicData></a:graphic>")
                    .append(p.isFloating() ? "</wp:anchor></w:drawing>" : "</wp:inline></w:drawing>");
            return;
        }
        b.append("<a:graphic><a:graphicData uri=\"http://schemas.microsoft.com/office/word/2010/")
                .append("wordprocessingShape\">");
        shapeBody(b, s, cx, cy, -1, true);
        b.append("</a:graphicData></a:graphic>")
                .append(p.isFloating() ? "</wp:anchor></w:drawing>" : "</wp:inline></w:drawing>");
    }

    private static final long EMU = 12700;

    // the SmartArt parts to write: part name, content
    private final List<String[]> diagramParts = new ArrayList<String[]>();
    private final List<byte[]> diagramBytes = new ArrayList<byte[]>();

    private static final String[] DIAGRAM_NAMES = {"data", "layout", "quickStyle", "colors", "drawing"};
    private static final String[] DIAGRAM_TYPES = {"diagramData", "diagramLayout", "diagramQuickStyle",
        "diagramColors", "drawing"};

    // SmartArt as Word writes it: a dgm:relIds naming the data model, layout, quick style and
    // colours, with the drawing part tied to the data model. A diagram nobody edited keeps the
    // parts it was read from; an edited one gets them generated from the outline, the drawing
    // laid out by our own layout code
    private void smartArt(StringBuilder b, Picture p, DrawingGraphic g) {
        int k = diagramParts.size() / 5 + 1;
        String[] ids = new String[5];
        for (int i = 0; i < 5; i++) {
            ids[i] = "rIdDgm" + k + DIAGRAM_NAMES[i];
            String name = "diagrams/" + DIAGRAM_NAMES[i] + k + ".xml";
            String type = i == 4 ? SmartArtParts.DRAWING_REL : DIAGRAM_TYPES[i];
            rels.add(new String[] {ids[i], type, name, ""});
            diagramParts.add(new String[] {"word/" + name, DIAGRAM_TYPES[i]});
        }
        SmartArtParts kept = g.docxParts;
        if (kept != null && kept.describes(g) && kept.original[4] == null) {
            // read with no drawing part (Word lays such a diagram out itself on open): the
            // four parts it was read from stand as they were, beside a drawing of our own
            // layout that the data model, naming none, leaves for Word to replace
            for (int i = 0; i < 4; i++) {
                diagramBytes.add(kept.original[i]);
            }
            diagramBytes.add(utf8(SmartArtParts.drawingXml(g, p.width, p.height)));
        } else if (kept != null && kept.describes(g)) {
            // the original data model names its drawing part by its own relationship id;
            // rewrite only that attribute so the kept drawing stays attached
            byte[] data = kept.original[0];
            String dm = utf8(data);
            int at = dm.indexOf("dataModelExt");
            int rel = at < 0 ? -1 : dm.indexOf("relId=\"", at);
            int end = rel < 0 ? -1 : dm.indexOf('"', rel + 7);
            if (end > 0) {
                data = utf8(dm.substring(0, rel + 7) + ids[4] + dm.substring(end));
            }
            diagramBytes.add(data);
            for (int i = 1; i < 5; i++) {
                diagramBytes.add(kept.original[i]);
            }
        } else {
            diagramBytes.add(utf8(SmartArtParts.dataXml(g, ids[4])));
            diagramBytes.add(utf8(SmartArtParts.layoutXml(g)));
            diagramBytes.add(utf8(SmartArtParts.styleXml()));
            diagramBytes.add(utf8(SmartArtParts.colorsXml(g)));
            diagramBytes.add(utf8(SmartArtParts.drawingXml(g, p.width, p.height)));
        }
        b.append("<a:graphic><a:graphicData uri=\"").append(SmartArtParts.DGM).append("\"><dgm:relIds ")
                .append("xmlns:dgm=\"").append(SmartArtParts.DGM).append("\" r:dm=\"").append(ids[0])
                .append("\" r:lo=\"").append(ids[1]).append("\" r:qs=\"").append(ids[2]).append("\" r:cs=\"")
                .append(ids[3]).append("\"/></a:graphicData></a:graphic>")
                .append(p.isFloating() ? "</wp:anchor></w:drawing>" : "</wp:inline></w:drawing>");
    }

    // the chart parts to write: word/charts/chartN.xml, from the writer every editor shares
    private final List<String> chartNames = new ArrayList<String>();
    private final List<byte[]> chartBytes = new ArrayList<byte[]>();

    // a chart as Word writes it: a c:chart naming its own chart part, which Word, LibreOffice
    // and this reader all open as a live chart
    private boolean chart(StringBuilder b, Picture p, DrawingGraphic g) {
        byte[] part;
        ChartSpec back;
        try {
            part = ChartXml.write(g.toChartSpec(), p.width, p.height);
            back = ChartXml.readSpec(part);
        } catch (IOException e) {
            // written to memory, so it does not happen; the drawn group below still saves it
            return false;
        }
        // a chart part holds numbers only: a cell that is not one (text, a blank kept as
        // typed) would read back changed, so such a chart keeps the drawn group, whose first
        // shape carries the source exactly
        // options are compared as the spec carries them (an option the kind ignores, such as
        // a secondary axis left on a line chart, is not lost by the part), the table as typed
        DrawingGraphic read = back == null ? null : DrawingGraphic.fromChartSpec(back);
        if (read == null || !read.body.equals(g.body)
                || !read.equals(DrawingGraphic.fromChartSpec(g.toChartSpec()))) {
            return false;
        }
        int k = chartNames.size() + 1;
        String id = "rIdChart" + k;
        String name = "charts/chart" + k + ".xml";
        rels.add(new String[] {id, "chart", name, ""});
        chartNames.add("word/" + name);
        chartBytes.add(part);
        b.append("<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/")
                .append("chart\"><c:chart xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/")
                .append("chart\" r:id=\"").append(id).append("\"/></a:graphicData></a:graphic>")
                .append(p.isFloating() ? "</wp:anchor></w:drawing>" : "</wp:inline></w:drawing>");
        return true;
    }

    private static byte[] utf8(String s) {
        return StringUtil.getBytes(s);
    }

    private static String utf8(byte[] b) {
        return StringUtil.newString(b);
    }

    // one painted mark of SmartArt, a chart or ink as a group member: a freeform path with its
    // fill and line, or a frameless text box
    private static void markShape(StringBuilder b, DrawingGraphic.Mark m, int id) {
        b.append("<wps:wsp><wps:cNvPr id=\"").append(id).append("\" name=\"Part ").append(id)
                .append("\"/>");
        if (m.text != null) {
            b.append("<wps:cNvSpPr txBox=\"1\"/><wps:spPr><a:xfrm><a:off x=\"")
                    .append(Math.round(m.tx * EMU)).append("\" y=\"").append(Math.round(m.ty * EMU))
                    .append("\"/><a:ext cx=\"").append(Math.max(1, Math.round(m.tw * EMU)))
                    .append("\" cy=\"").append(Math.max(1, Math.round(m.th * EMU)))
                    .append("\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>")
                    .append("<a:noFill/><a:ln><a:noFill/></a:ln></wps:spPr><wps:txbx><w:txbxContent>");
            int start = 0;
            while (true) {
                int nl = m.text.indexOf('\n', start);
                b.append("<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"0\"/><w:jc w:val=\"")
                        .append("center\"/></w:pPr><w:r><w:rPr><w:color w:val=\"")
                        .append(DrawingShape.hex(m.textColor)).append("\"/><w:sz w:val=\"")
                        .append(Math.max(2, Math.round(m.textSize * 2)))
                        .append("\"/></w:rPr><w:t xml:space=\"preserve\">");
                esc(b, nl < 0 ? m.text.substring(start) : m.text.substring(start, nl));
                b.append("</w:t></w:r></w:p>");
                if (nl < 0) {
                    break;
                }
                start = nl + 1;
            }
            b.append("</w:txbxContent></wps:txbx><wps:bodyPr lIns=\"0\" tIns=\"0\" rIns=\"0\" ")
                    .append("bIns=\"0\" anchor=\"ctr\"/></wps:wsp>");
            return;
        }
        com.codename1.ui.geom.GeneralPath path = m.path;
        if (path == null) {
            b.append("<wps:cNvSpPr/><wps:spPr/><wps:bodyPr/></wps:wsp>");
            return;
        }
        b.append("<wps:cNvSpPr/><wps:spPr>");
        markGeometry(b, m);
        b.append("</wps:spPr><wps:bodyPr/></wps:wsp>");
    }

    // the transform, freeform geometry, fill and line of a painted mark, the inside of a spPr
    static void markGeometry(StringBuilder b, DrawingGraphic.Mark m) {
        com.codename1.ui.geom.GeneralPath path = m.path;
        if (path == null) {
            return;
        }
        float[] box = DrawingGraphic.pathBounds(path);
        long w = Math.max(1, Math.round((box[2] - box[0]) * EMU));
        long h = Math.max(1, Math.round((box[3] - box[1]) * EMU));
        b.append("<a:xfrm><a:off x=\"").append(Math.round(box[0] * EMU))
                .append("\" y=\"").append(Math.round(box[1] * EMU)).append("\"/><a:ext cx=\"")
                .append(w).append("\" cy=\"").append(h).append("\"/></a:xfrm><a:custGeom><a:avLst/>")
                .append("<a:gdLst/><a:ahLst/><a:cxnLst/><a:rect l=\"0\" t=\"0\" r=\"r\" b=\"b\"/>")
                .append("<a:pathLst><a:path w=\"").append(w).append("\" h=\"").append(h);
        b.append(m.fill < 0 ? "\" fill=\"none\">" : "\">");
        PathIterator it = path.getPathIterator();
        float[] c = new float[6];
        while (!it.isDone()) {
            int seg = it.currentSegment(c);
            if (seg == PathIterator.SEG_CLOSE) {
                b.append("<a:close/>");
            } else {
                String tag = seg == PathIterator.SEG_MOVETO ? "a:moveTo" : seg == PathIterator.SEG_LINETO
                        ? "a:lnTo" : seg == PathIterator.SEG_CUBICTO ? "a:cubicBezTo" : "a:quadBezTo";
                int pts = seg == PathIterator.SEG_CUBICTO ? 3 : seg == PathIterator.SEG_QUADTO ? 2 : 1;
                b.append('<').append(tag).append('>');
                for (int i = 0; i < pts; i++) {
                    b.append("<a:pt x=\"").append(Math.round((c[i * 2] - box[0]) * EMU))
                            .append("\" y=\"").append(Math.round((c[i * 2 + 1] - box[1]) * EMU))
                            .append("\"/>");
                }
                b.append("</").append(tag).append('>');
            }
            it.next();
        }
        b.append("</a:path></a:pathLst></a:custGeom>");
        markColor(b, m.fill, m.alpha);
        b.append("<a:ln w=\"").append(Math.round(m.lineWidth * EMU))
                .append(m.line >= 0 ? "\" cap=\"rnd\">" : "\">");
        markColor(b, m.line, m.alpha);
        if (m.line >= 0) {
            b.append("<a:round/>");
        }
        b.append("</a:ln>");
    }

    private static void markColor(StringBuilder b, int color, float alpha) {
        if (color < 0 || alpha >= 1) {
            solid(b, color);
            return;
        }
        b.append("<a:solidFill><a:srgbClr val=\"").append(DrawingShape.hex(color))
                .append("\"><a:alpha val=\"").append(Math.round(alpha * 100000))
                .append("\"/></a:srgbClr></a:solidFill>");
    }

    // a wps:wsp; `id` names it inside a group (negative outside one)
    private void shapeBody(StringBuilder b, DrawingShape s, long cx, long cy, int id,
            boolean rotate) {
        b.append("<wps:wsp>");
        if (id >= 0) {
            b.append("<wps:cNvPr id=\"").append(id).append("\" name=\"Source ").append(id)
                    .append("\"/>");
        }
        b.append(s.textBox ? "<wps:cNvSpPr txBox=\"1\"/>" : "<wps:cNvSpPr/>");
        b.append("<wps:spPr><a:xfrm");
        if (rotate && s.rotation != 0) {
            b.append(" rot=\"").append(s.rotation * 60000L).append('"');
        }
        b.append("><a:off x=\"0\" y=\"0\"/><a:ext cx=\"").append(cx)
                .append("\" cy=\"").append(cy).append("\"/></a:xfrm><a:prstGeom prst=\"")
                .append(s.geometry).append("\"><a:avLst/></a:prstGeom>");
        solid(b, s.isLine() ? -1 : s.fill);
        b.append("<a:ln w=\"").append(Math.round(s.lineWidth * 12700.0)).append("\">");
        solid(b, s.line);
        b.append("</a:ln>");
        if (s.shadow) {
            b.append("<a:effectLst><a:outerShdw blurRad=\"38100\" dist=\"38100\" dir=\"2700000\">")
                    .append("<a:srgbClr val=\"7F7F7F\"/></a:outerShdw></a:effectLst>");
        }
        String extra = s.extraValue();
        if (extra != null) {
            // the editable source, so SmartArt, a chart or ink re-opens editable here; Word
            // ignores an extension it does not know
            b.append("<a:extLst><a:ext uri=\"urn:codenameone:drawing\"><cn1:cn1drawing ")
                    .append("xmlns:cn1=\"urn:codenameone:drawing\" v=\"");
            esc(b, extra);
            b.append("\"/></a:ext></a:extLst>");
        }
        b.append("</wps:spPr>");
        if (s.chain() != null && s.chainSequence() > 0) {
            // a later box of a chain: Word keeps the text on the first box only
            b.append("<wps:linkedTxbx id=\"").append(chainNumber(s.chain()))
                    .append("\" seq=\"").append(s.chainSequence()).append("\"/>");
        } else if (s.content() != null) {
            b.append("<wps:txbx");
            if (s.chain() != null) {
                b.append(" id=\"").append(chainNumber(s.chain())).append('"');
            }
            b.append("><w:txbxContent>");
            blocks(b, s.content());
            b.append("</w:txbxContent></wps:txbx>");
        } else if (s.text.length() > 0) {
            b.append("<wps:txbx><w:txbxContent>");
            int start = 0;
            while (true) {
                int nl = s.text.indexOf('\n', start);
                String para = nl < 0 ? s.text.substring(start) : s.text.substring(start, nl);
                b.append("<w:p><w:pPr>");
                if (s.textDirection != Paragraph.DIRECTION_INHERIT) {
                    // the box's reading direction, on each of its paragraphs as Word keeps it
                    b.append(s.textDirection == Paragraph.DIRECTION_RTL ? "<w:bidi/>" : "<w:bidi w:val=\"0\"/>");
                }
                b.append("<w:jc w:val=\"").append(s.textBox ? "left" : "center")
                        .append("\"/></w:pPr><w:r><w:rPr>");
                if (s.bold) {
                    b.append("<w:b/>");
                }
                b.append("<w:color w:val=\"").append(DrawingShape.hex(s.textColor))
                        .append("\"/><w:sz w:val=\"").append(Math.round(s.textSize * 2))
                        .append("\"/></w:rPr><w:t xml:space=\"preserve\">");
                esc(b, para);
                b.append("</w:t></w:r></w:p>");
                if (nl < 0) {
                    break;
                }
                start = nl + 1;
            }
            b.append("</w:txbxContent></wps:txbx>");
        }
        b.append(s.upwardText ? "<wps:bodyPr vert=\"vert270\" anchor=\"" : s.verticalText
                ? "<wps:bodyPr vert=\"vert\" anchor=\"" : "<wps:bodyPr anchor=\"").append(DrawingShape.TOP.equals(s.anchor) ? "t"
                : DrawingShape.BOTTOM.equals(s.anchor) ? "b" : "ctr").append('"');
        String warp = s.warpPreset();
        if (warp == null) {
            b.append("/>");
        } else {
            b.append("><a:prstTxWarp prst=\"").append(warp)
                    .append("\"><a:avLst/></a:prstTxWarp></wps:bodyPr>");
        }
        b.append("</wps:wsp>");
    }

    // ------------------------------------------------------------------ tables

    private void table(StringBuilder b, Table t) {
        int columns = t.columns();
        // twips per column: the table's own widths, or 6.25in shared equally
        int[] width = new int[columns];
        List<Float> widths = t.columnWidths();
        for (int c = 0; c < columns; c++) {
            width[c] = widths.size() == columns
                    ? Math.max(1, Math.round(widths.get(c).floatValue() * 20))
                    : 9000 / Math.max(1, columns);
        }
        b.append("<w:tbl><w:tblPr>");
        int inner = b.length();
        if (t.style().length() > 0) {
            b.append("<w:tblStyle w:val=\"");
            esc(b, t.style());
            b.append("\"/>");
        }
        if (t.rtl()) {
            b.append("<w:bidiVisual/>");
        }
        b.append("<w:tblW w:w=\"0\" w:type=\"auto\"/>");
        if (t.propMarkup().indexOf("<w:tblBorders") < 0) {
            // the source's own borders, with their colours, ride in the carried markup
            b.append("<w:tblBorders>");
            String[] sides = {"top", "left", "bottom", "right", "insideH", "insideV"};
            for (String side : sides) {
                b.append("<w:").append(side).append(" w:val=\"single\" w:sz=\"4\" w:space=\"0\" ")
                        .append("w:color=\"auto\"/>");
            }
            b.append("</w:tblBorders>");
        }
        // the default look spelled out too, as Word writes it
        if (t.lookMarkup().length() > 0) {
            b.append(t.lookMarkup());
        } else {
            String hex = Integer.toHexString(t.look());
            b.append("<w:tblLook w:val=\"").append("0000".substring(Math.min(4, hex.length()))).append(hex)
                    .append("\"/>");
        }
        if (t.caption().length() > 0) {
            b.append("<w:tblCaption w:val=\"");
            esc(b, t.caption());
            b.append("\"/>");
        }
        if (t.description().length() > 0) {
            b.append("<w:tblDescription w:val=\"");
            esc(b, t.description());
            b.append("\"/>");
        }
        if (t.propMarkup().length() > 0) {
            String sorted = schemaOrder(b.substring(inner) + t.propMarkup(), TBLPR_ORDER);
            b.setLength(inner);
            b.append(sorted);
        }
        // the tracked property change, CT_TblPr's last child
        b.append(t.propChange());
        b.append("</w:tblPr><w:tblGrid>");
        for (int c = 0; c < columns; c++) {
            b.append("<w:gridCol w:w=\"").append(width[c]).append("\"/>");
        }
        // the grid's tracked change, while the widths are the ones it was read beside
        b.append(t.gridChange());
        b.append("</w:tblGrid>");
        for (int r = 0; r < t.rows(); r++) {
            // the row-level content controls the row was read in, each opened at its first
            // row: those the previous row shared stay open
            List<String> wraps = t.rowWrapLevels(r);
            for (int k = sharedWraps(wraps, r == 0 ? null : t.rowWrapLevels(r - 1));
                    k < wraps.size(); k++) {
                String wrap = wraps.get(k);
                b.append("<w:sdt>").append(wrap, wrap.indexOf('\n') + 1, wrap.length())
                        .append("<w:sdtContent>");
            }
            b.append("<w:tr>");
            String rowKept = t.rowMarkup(r);
            if (rowKept.startsWith("<w:tblPrEx")) {
                // the row's table property exceptions, which precede its trPr
                int end = rowKept.indexOf("</w:tblPrEx>");
                int cut = end < 0 ? rowKept.indexOf("/>") + 2 : end + "</w:tblPrEx>".length();
                b.append(rowKept, 0, cut);
                rowKept = rowKept.substring(cut);
            }
            int skip = t.gridBefore(r);
            if (skip > 0) {
                // trPr's children are a choice, in any order
                rowKept = "<w:gridBefore w:val=\"" + skip + "\"/>" + t.gridBeforeMarkup(r) + rowKept;
            }
            if (r < t.headerRows) {
                // made a header row after it was read: a carried "not a header" goes
                rowKept = dropCarried(rowKept, "<w:tblHeader ");
            }
            String rowChange = "";
            int changeAt = rowKept.indexOf("<w:trPrChange");
            if (changeAt >= 0) {
                // the tracked change of the row's properties goes last, after its revision
                int end = rowKept.indexOf("</w:trPrChange>", changeAt);
                end = end < 0 ? rowKept.indexOf("/>", changeAt) + 2 : end + 15;
                rowChange = rowKept.substring(changeAt, end);
                rowKept = rowKept.substring(0, changeAt) + rowKept.substring(end);
            }
            Revision rowRev = t.getRowRevision(r);
            if (rowChange.length() > 0 || r < t.headerRows || t.rowHeight(r) > 0 || rowKept.length() > 0 || rowRev != null) {
                b.append("<w:trPr>").append(rowKept);
                if (t.rowHeight(r) > 0) {
                    b.append("<w:trHeight w:val=\"").append(Math.round(t.rowHeight(r) * 20)).append("\"/>");
                }
                if (r < t.headerRows) {
                    b.append("<w:tblHeader/>");
                }
                if (rowRev != null) {
                    // after the choice of row properties, as CT_TrPr orders it
                    revisionMark(b, rowRev.isDeletion() ? "w:del" : "w:ins", rowRev);
                }
                b.append(rowChange).append("</w:trPr>");
            }
            int c = skip;
            while (c < columns) {
                Table.Merge m = mergeAt(t, r, c);
                int span = 1;
                String vmerge = null;
                List<Block> cell = t.cell(r, c);
                if (m != null) {
                    span = m.columns;
                    if (m.rows > 1) {
                        vmerge = m.row == r ? "restart" : "continue";
                    }
                    if (m.row != r) {
                        // a vMerge continuation keeps the paragraphs the source gave it (Word
                        // keeps them under the merge, and they return when it is split); the
                        // grid holds them at the range's first column
                        cell = t.cell(r, m.column);
                    }
                    c = m.column;
                }
                int cellWidth = 0;
                for (int k = c; k < Math.min(columns, c + span); k++) {
                    cellWidth += width[k];
                }
                Table.CellFormat wrapped = t.cellFormat(r, c);
                String wrapper = wrapped == null ? null : wrapped.docxWrapper;
                if (wrapper != null) {
                    // the content control the source wrapped this cell in, kept around it
                    b.append("<w:sdt>").append(wrapper).append("<w:sdtContent>");
                }
                int wrapDepth = 0;
                if (wrapper != null) {
                    wrapDepth = 1;
                    String nest = Table.CellFormat.NESTED_SDT;
                    for (int i = wrapper.indexOf(nest); i >= 0; i = wrapper.indexOf(nest, i + 1)) {
                        wrapDepth++;
                    }
                }
                b.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(cellWidth)
                        .append("\" w:type=\"dxa\"/>");
                if (span > 1) {
                    b.append("<w:gridSpan w:val=\"").append(span).append("\"/>");
                }
                if (vmerge != null) {
                    b.append("restart".equals(vmerge) ? "<w:vMerge w:val=\"restart\"/>"
                            : "<w:vMerge/>");
                }
                cellFormat(b, t.cellFormat(r, c));
                Revision cellRev = t.cellFormat(r, c).getRevision();
                if (cellRev != null) {
                    // after hideMark and headers, as CT_TcPr orders them
                    revisionMark(b, cellRev.isDeletion() ? "w:cellDel" : "w:cellIns", cellRev);
                }
                if (t.cellFormat(r, c).docxPrChange != null) {
                    // CT_TcPr's last child
                    b.append(t.cellFormat(r, c).docxPrChange);
                }
                b.append("</w:tcPr>");
                blocks(b, cell);
                if (cell.isEmpty() || !(cell.get(cell.size() - 1) instanceof Paragraph)) {
                    b.append("<w:p/>");
                }
                b.append("</w:tc>");
                for (int k = 0; k < wrapDepth; k++) {
                    b.append("</w:sdtContent></w:sdt>");
                }
                c += span;
            }
            b.append("</w:tr>");
            for (int k = wraps.size() - 1;
                    k >= sharedWraps(wraps, r + 1 == t.rows() ? null : t.rowWrapLevels(r + 1)); k--) {
                b.append("</w:sdtContent></w:sdt>");
            }
        }
        b.append("</w:tbl>");
    }

    /// How many outermost row-level controls `a` and `b` share (none when `b` is null).
    private static int sharedWraps(List<String> a, List<String> b) {
        int n = 0;
        while (b != null && n < a.size() && n < b.size() && a.get(n).equals(b.get(n))) {
            n++;
        }
        return n;
    }

    /// The cell's borders, shading, margins and vertical alignment, in the schema's order.
    private static void cellFormat(StringBuilder b, Table.CellFormat f) {
        if (f.docxBorders() != null) {
            b.append(f.docxBorders());
        } else if (f.borderWidth >= 0) {
            b.append("<w:tcBorders>");
            String[] sides = {"top", "left", "bottom", "right"};
            for (String side : sides) {
                b.append("<w:").append(side);
                if (f.borderWidth == 0) {
                    b.append(" w:val=\"nil\"/>");
                } else {
                    b.append(" w:val=\"single\" w:sz=\"").append(Math.max(2, Math.round(f.borderWidth * 8)))
                            .append("\" w:space=\"0\" w:color=\"").append(Ids.hex(f.borderColor)).append("\"/>");
                }
            }
            b.append("</w:tcBorders>");
        }
        if (f.docxShd() != null) {
            b.append(f.docxShd());
        } else if (f.shading >= 0) {
            b.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"").append(Ids.hex(f.shading))
                    .append("\"/>");
        }
        if (f.docxNoWrap) {
            b.append("<w:noWrap/>");
        }
        if (f.margin >= 0) {
            int tw = Math.round(f.margin * 20);
            b.append("<w:tcMar>");
            String[] sides = {"top", "left", "bottom", "right"};
            for (String side : sides) {
                b.append("<w:").append(side).append(" w:w=\"").append(tw).append("\" w:type=\"dxa\"/>");
            }
            b.append("</w:tcMar>");
        }
        if (f.isVertical()) {
            b.append("<w:textDirection w:val=\"")
                    .append(f.textDirection == Table.CellFormat.TOP_TO_BOTTOM ? "tbRl" : "btLr").append("\"/>");
        }
        if (f.verticalAlign != Table.CellFormat.TOP) {
            b.append("<w:vAlign w:val=\"").append(f.verticalAlign == Table.CellFormat.CENTER ? "center" : "bottom")
                    .append("\"/>");
        }
        if (f.docxHideMark) {
            b.append("<w:hideMark/>");
        }
    }

    private static Table.Merge mergeAt(Table t, int r, int c) {
        for (Table.Merge m : t.merges) {
            if (m.contains(r, c)) {
                return m;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ escaping

    static void esc(StringBuilder b, String s) {
        if (s == null) {
            return;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&':
                    b.append("&amp;");
                    break;
                case '<':
                    b.append("&lt;");
                    break;
                case '>':
                    b.append("&gt;");
                    break;
                case '"':
                    b.append("&quot;");
                    break;
                default:
                    if (c < 0x20 && c != '\t' && c != '\n' && c != '\r' || c == 0xfffe
                            || c == 0xffff) {
                        b.append(' ');
                    } else {
                        b.append(c);
                    }
            }
        }
    }

    // the horizontal placement of a floating picture: its offset from the column, or its alignment
    private static String positionH(Picture p) {
        if (p.hasOffsetX()) {
            return "<wp:posOffset>" + Math.round(p.offsetX * 12700.0) + "</wp:posOffset>";
        }
        return "<wp:align>" + p.align + "</wp:align>";
    }

    /// Writes a theme colour reference back as the `w:themeColor` family of attributes.
    private static void themeAttrs(StringBuilder b, String ref, String scheme, String tint, String shade) {
        if (ref == null || ref.length() == 0) {
            return;
        }
        b.append(' ').append(scheme).append("=\"").append(DocTheme.refPart(ref, 0)).append('"');
        String t = DocTheme.refPart(ref, 1);
        if (t.length() > 0) {
            b.append(' ').append(tint).append("=\"").append(t).append('"');
        }
        String h = DocTheme.refPart(ref, 2);
        if (h.length() > 0) {
            b.append(' ').append(shade).append("=\"").append(h).append('"');
        }
    }
}
