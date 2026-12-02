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

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Even-page and per-section headers and footers, linking a section to the one before it,
/// and the page watermark: laid out, and kept by every format that holds page furniture.
class SectionHeadersTest {
    private static List<Block> one(String id, String text) {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph(id, RichText.of(text)));
        return b;
    }

    private static Document sample() {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p1", RichText.of("Part one")));
        b.add(new SectionBreak("s1", PageSpec.A4, true));
        b.add(new Paragraph("p2", RichText.of("Still linked")));
        b.add(new SectionBreak("s2", PageSpec.A4, true, new HeaderFooters(
                one("h3", "Chapter head"), one("f3", "Chapter foot"), null, null, null, null)));
        b.add(new Paragraph("p3", RichText.of("Part two")));
        Document d = new Document(b, PageSpec.A4, "Sections", 20);
        return d.withHeaders(one("h1", "Odd head"), one("f1", "Odd foot"), null, null)
                .withEvenHeaders(one("h2", "Even head"), one("f2", "Even foot"))
                .withWatermark("DRAFT & <SECRET>");
    }

    private static Document roundTrip(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    private static String text(List<Block> blocks) {
        if (blocks == null) {
            return null;
        }
        StringBuilder s = new StringBuilder();
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                s.append(((Paragraph) b).text.toString());
            }
        }
        return s.toString();
    }

    private static List<SectionBreak> breaks(Document d) {
        List<SectionBreak> out = new ArrayList<SectionBreak>();
        for (Block b : d.blocks) {
            if (b instanceof SectionBreak) {
                out.add((SectionBreak) b);
            }
        }
        return out;
    }

    private static void check(Document back) {
        assertEquals("Odd head", text(back.header));
        assertEquals("Odd foot", text(back.footer));
        assertEquals("Even head", text(back.evenHeader));
        assertEquals("Even foot", text(back.evenFooter));
        assertEquals("DRAFT & <SECRET>", back.watermark);
        List<SectionBreak> br = breaks(back);
        assertEquals(2, br.size());
        assertNull(br.get(0).headers, "an unchanged section reads back linked");
        assertNotNull(br.get(1).headers);
        assertEquals("Chapter head", text(br.get(1).headers.header));
        assertEquals("Chapter foot", text(br.get(1).headers.footer));
        assertNull(br.get(1).headers.evenHeader, "an even copy of the default is no even pair");
        List<HeaderFooters> sets = back.sectionHeaderFooters();
        assertEquals("Odd head", text(sets.get(1).header));
        assertEquals("Chapter head", text(sets.get(2).header));
    }

    @Test
    void nativeKeepsEverything() throws IOException {
        Document d = sample();
        assertEquals(d, roundTrip(d, Document.Format.NATIVE));
    }

    @Test
    void docxKeepsSectionsEvenPagesAndWatermark() throws IOException {
        check(roundTrip(sample(), Document.Format.DOCX));
    }

    @Test
    void odtKeepsSectionsEvenPagesAndWatermark() throws IOException {
        check(roundTrip(sample(), Document.Format.ODT));
    }

    @Test
    void watermarkAloneReadsBackAsNoHeader() throws IOException {
        Document d = new Document().withWatermark("CONFIDENTIAL");
        for (Document.Format f : new Document.Format[] {Document.Format.DOCX,
                Document.Format.ODT}) {
            Document back = roundTrip(d, f);
            assertEquals("CONFIDENTIAL", back.watermark, f.name());
            assertTrue(back.header.isEmpty(), f.name());
        }
    }

    private static String headOf(DocumentLayout l, int page) {
        LayoutPage p = l.getPage(page);
        StringBuilder s = new StringBuilder();
        for (LayoutItem it : p.getItems()) {
            if (it.kind == LayoutItem.TEXT && it.paragraphId == null && it.text != null) {
                s.append(it.text);
            }
        }
        return s.toString();
    }

    @Test
    void layoutPicksOddEvenAndSectionHeaders() {
        DocumentLayout l = new DocumentLayout(sample(), DocumentLayoutTest.FIXED);
        assertEquals(3, l.getPageCount());
        assertTrue(headOf(l, 0).contains("Odd head"), headOf(l, 0));
        assertTrue(headOf(l, 1).contains("Even head"), headOf(l, 1));
        assertTrue(headOf(l, 2).contains("Chapter head"), headOf(l, 2));
        int marks = 0;
        for (int p = 0; p < 3; p++) {
            LayoutItem first = null;
            for (LayoutItem it : l.getPage(p).getItems()) {
                if (it.kind == LayoutItem.WATERMARK) {
                    marks++;
                    assertEquals("DRAFT & <SECRET>", it.text);
                    assertNull(it.paragraphId);
                }
                if (first == null && it.kind != LayoutItem.FILL) {
                    first = it;
                }
            }
            assertEquals(LayoutItem.WATERMARK, first.kind, "drawn behind the body");
        }
        assertEquals(3, marks);
    }

    @Test
    void sectionFirstPageHeaderStartsWithTheSection() {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p1", RichText.of("One")));
        b.add(new SectionBreak("s1", PageSpec.A4, true, new HeaderFooters(one("h2", "Body"),
                null, one("h3", "Opening"), null, null, null)));
        b.add(new Paragraph("p2", RichText.of("Two")));
        Document d = new Document(b, PageSpec.A4, null, 10).withHeaders(one("h1", "Doc"), null,
                null, null);
        DocumentLayout l = new DocumentLayout(d, DocumentLayoutTest.FIXED);
        assertEquals(2, l.getPageCount());
        assertTrue(headOf(l, 0).contains("Doc"));
        assertTrue(headOf(l, 1).contains("Opening"), headOf(l, 1));
    }

    @Test
    void pdfExportDrawsTheWatermark() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        sample().write(out, Document.Format.PDF);
        assertTrue(out.size() > 0);
    }

    /// A header holding a watermark is written back as the file had it while the watermark
    /// is unchanged, its shape's real size included; a new watermark is the writer's own.
    @Test
    void watermarkHeaderIsKeptAsReadUntilTheWatermarkChanges() throws IOException {
        ByteArrayOutputStream first = new ByteArrayOutputStream();
        new Document().withWatermark("CONFIDENTIAL").write(first, Document.Format.DOCX);
        java.util.Map<String, byte[]> parts = unzip(first.toByteArray());
        String header = null;
        for (java.util.Map.Entry<String, byte[]> e : parts.entrySet()) {
            String v = new String(e.getValue(), "UTF-8");
            if (e.getKey().startsWith("word/header") && v.indexOf("width:468pt") > 0) {
                header = e.getKey();
                parts.put(header, v.substring(0, v.indexOf("width:468pt")).concat("width:515.75pt")
                        .concat(v.substring(v.indexOf("width:468pt") + 11)).getBytes("UTF-8"));
            }
        }
        assertNotNull(header);
        Document d = Document.read(new ByteArrayInputStream(zip(parts)), Document.Format.DOCX);
        assertEquals("CONFIDENTIAL", d.watermark);
        assertTrue(headers(d).indexOf("width:515.75pt") > 0);
        String changed = headers(d.withWatermark("OTHER"));
        assertTrue(changed.indexOf("width:468pt") > 0, changed);
        assertTrue(changed.indexOf("OTHER") > 0, changed);
    }

    /// An even page header named while odd and even pages are off is not shown, and is
    /// written back as the file had it rather than dropped.
    @Test
    void hiddenEvenHeaderIsWrittenBack() throws IOException {
        ByteArrayOutputStream first = new ByteArrayOutputStream();
        Document base = new Document();
        List<Block> head = new ArrayList<Block>();
        head.add(new Paragraph("h", RichText.of("Shown", TextStyle.DEFAULT)));
        base.withHeaders(head, null, null, null).write(first, Document.Format.DOCX);
        java.util.Map<String, byte[]> parts = unzip(first.toByteArray());
        String doc = new String(parts.get("word/document.xml"), "UTF-8");
        int sect = doc.indexOf('>', doc.lastIndexOf("<w:sectPr")) + 1;
        doc = doc.substring(0, sect) + "<w:headerReference w:type=\"even\" r:id=\"rIdHid\"/>"
                + doc.substring(sect);
        parts.put("word/document.xml", doc.getBytes("UTF-8"));
        String rels = new String(parts.get("word/_rels/document.xml.rels"), "UTF-8");
        rels = rels.replace("</Relationships>", "<Relationship Id=\"rIdHid\" Type=\"http://schemas."
                + "openxmlformats.org/officeDocument/2006/relationships/header\" Target=\"hidden1.xml\"/>"
                + "</Relationships>");
        parts.put("word/_rels/document.xml.rels", rels.getBytes("UTF-8"));
        String ct = new String(parts.get("[Content_Types].xml"), "UTF-8");
        ct = ct.replace("</Types>", "<Override PartName=\"/word/hidden1.xml\" ContentType=\"application/"
                + "vnd.openxmlformats-officedocument.wordprocessingml.header+xml\"/></Types>");
        parts.put("[Content_Types].xml", ct.getBytes("UTF-8"));
        parts.put("word/hidden1.xml", ("<?xml version=\"1.0\"?><w:hdr xmlns:w=\"http://schemas."
                + "openxmlformats.org/wordprocessingml/2006/main\"><w:p><w:pPr><w:jc w:val=\"right\"/>"
                + "</w:pPr><w:r><w:t>Hidden even</w:t></w:r></w:p></w:hdr>").getBytes("UTF-8"));
        Document d = Document.read(new ByteArrayInputStream(zip(parts)), Document.Format.DOCX);
        assertNull(d.evenHeader);
        String written = headers(d);
        assertTrue(written.indexOf("Hidden even") > 0, written);
        assertTrue(written.indexOf("Shown") > 0, written);
        ByteArrayOutputStream again = new ByteArrayOutputStream();
        d.write(again, Document.Format.DOCX);
        String body = new String(unzip(again.toByteArray()).get("word/document.xml"), "UTF-8");
        assertTrue(body.indexOf("w:type=\"even\"") > 0, body);
        Document back = Document.read(new ByteArrayInputStream(again.toByteArray()), Document.Format.DOCX);
        assertNull(back.evenHeader);
        assertEquals("Shown", text(back.header));
    }

    /// A first-page header holding only a watermark, named while the title page is off, is
    /// written back rather than dropped; the document itself gains no watermark from it.
    @Test
    void hiddenFirstHeaderWithWatermarkIsWrittenBack() throws IOException {
        java.util.Map<String, byte[]> parts = withSectionChild("<w:headerReference w:type=\"first\" "
                + "r:id=\"rIdHid\"/>");
        addHeaderPart(parts, "<?xml version=\"1.0\"?><w:hdr xmlns:w=\"http://schemas.openxmlformats.org/"
                + "wordprocessingml/2006/main\" xmlns:v=\"urn:schemas-microsoft-com:vml\"><w:p><w:r><w:pict>"
                + "<v:shape id=\"PowerPlusWaterMarkObject1\" style=\"position:absolute\"><v:textpath "
                + "string=\"DRAFT\"/></v:shape></w:pict></w:r></w:p></w:hdr>");
        Document d = Document.read(new ByteArrayInputStream(zip(parts)), Document.Format.DOCX);
        assertEquals("", d.watermark);
        String written = headers(d);
        assertTrue(written.indexOf("PowerPlusWaterMarkObject1") > 0, written);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.DOCX);
        String body = new String(unzip(out.toByteArray()).get("word/document.xml"), "UTF-8");
        assertTrue(body.indexOf("w:type=\"first\"") > 0, body);
        assertTrue(body.indexOf("<w:titlePg") < 0, body);
    }

    /// A title page with no first-page reference still shows its first page bare after a save.
    @Test
    void titlePageWithoutReferencesSurvives() throws IOException {
        java.util.Map<String, byte[]> parts = withSectionChild("<w:titlePg/>");
        Document d = Document.read(new ByteArrayInputStream(zip(parts)), Document.Format.DOCX);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.DOCX);
        String body = new String(unzip(out.toByteArray()).get("word/document.xml"), "UTF-8");
        assertTrue(body.indexOf("<w:titlePg/>") > 0, body);
        Document back = Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.DOCX);
        assertNotNull(back.headerFooters().firstHeader);
        assertEquals("Shown", text(back.header));
    }

    /// Columns of unequal widths go back as written, and an edited page writes its own.
    @Test
    void unequalColumnsAreKeptUntilEdited() throws IOException {
        java.util.Map<String, byte[]> parts = new java.util.LinkedHashMap<String, byte[]>(
                withSectionChild(""));
        String doc = new String(parts.get("word/document.xml"), "UTF-8");
        int cols = doc.lastIndexOf("<w:cols");
        int end = doc.indexOf("/>", cols) + 2;
        doc = doc.substring(0, cols) + "<w:cols w:space=\"708\" w:equalWidth=\"0\"><w:col w:w=\"2000\" "
                + "w:space=\"708\"/><w:col w:w=\"6000\"/></w:cols>" + doc.substring(end);
        parts.put("word/document.xml", doc.getBytes("UTF-8"));
        Document d = Document.read(new ByteArrayInputStream(zip(parts)), Document.Format.DOCX);
        assertEquals(2, d.page.columns);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.DOCX);
        String body = new String(unzip(out.toByteArray()).get("word/document.xml"), "UTF-8");
        assertTrue(body.indexOf("<w:col w:w=\"6000\"/>") > 0, body);
        out = new ByteArrayOutputStream();
        d.withPage(d.page.withColumns(3, 20)).write(out, Document.Format.DOCX);
        body = new String(unzip(out.toByteArray()).get("word/document.xml"), "UTF-8");
        assertTrue(body.indexOf("w:w=\"6000\"") < 0, body);
        assertTrue(body.indexOf("w:num=\"3\"") > 0, body);
    }

    /// A source file with one header and `child` added to its section properties.
    private static java.util.Map<String, byte[]> withSectionChild(String child) throws IOException {
        ByteArrayOutputStream first = new ByteArrayOutputStream();
        List<Block> head = new ArrayList<Block>();
        head.add(new Paragraph("h", RichText.of("Shown", TextStyle.DEFAULT)));
        new Document().withHeaders(head, null, null, null).write(first, Document.Format.DOCX);
        java.util.Map<String, byte[]> parts = unzip(first.toByteArray());
        String doc = new String(parts.get("word/document.xml"), "UTF-8");
        int sect = doc.indexOf('>', doc.lastIndexOf("<w:sectPr")) + 1;
        doc = doc.substring(0, sect) + child + doc.substring(sect);
        parts.put("word/document.xml", doc.getBytes("UTF-8"));
        return parts;
    }

    private static void addHeaderPart(java.util.Map<String, byte[]> parts, String xml) throws IOException {
        String rels = new String(parts.get("word/_rels/document.xml.rels"), "UTF-8");
        rels = rels.replace("</Relationships>", "<Relationship Id=\"rIdHid\" Type=\"http://schemas."
                + "openxmlformats.org/officeDocument/2006/relationships/header\" Target=\"hidden1.xml\"/>"
                + "</Relationships>");
        parts.put("word/_rels/document.xml.rels", rels.getBytes("UTF-8"));
        String ct = new String(parts.get("[Content_Types].xml"), "UTF-8");
        ct = ct.replace("</Types>", "<Override PartName=\"/word/hidden1.xml\" ContentType=\"application/"
                + "vnd.openxmlformats-officedocument.wordprocessingml.header+xml\"/></Types>");
        parts.put("[Content_Types].xml", ct.getBytes("UTF-8"));
        parts.put("word/hidden1.xml", xml.getBytes("UTF-8"));
    }

    private static String headers(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.DOCX);
        StringBuilder b = new StringBuilder();
        for (java.util.Map.Entry<String, byte[]> e : unzip(out.toByteArray()).entrySet()) {
            if (e.getKey().startsWith("word/header")) {
                b.append(new String(e.getValue(), "UTF-8"));
            }
        }
        return b.toString();
    }

    private static java.util.Map<String, byte[]> unzip(byte[] zip) throws IOException {
        java.util.Map<String, byte[]> m = new java.util.LinkedHashMap<String, byte[]>();
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new ByteArrayInputStream(zip));
        java.util.zip.ZipEntry e;
        while ((e = z.getNextEntry()) != null) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = z.read(buf)) > 0) {
                b.write(buf, 0, n);
            }
            m.put(e.getName(), b.toByteArray());
        }
        return m;
    }

    private static byte[] zip(java.util.Map<String, byte[]> m) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        java.util.zip.ZipOutputStream zo = new java.util.zip.ZipOutputStream(out);
        for (java.util.Map.Entry<String, byte[]> e : m.entrySet()) {
            zo.putNextEntry(new java.util.zip.ZipEntry(e.getKey()));
            zo.write(e.getValue());
            zo.closeEntry();
        }
        zo.close();
        return out.toByteArray();
    }
}
