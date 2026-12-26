/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The table of contents field: its switches, the entries it generates, its update in place
/// and its round trip through Word and OpenDocument.
class TableOfContentsTest extends UITestBase {
    private static Document sample() {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("h1", RichText.of("Intro")).withStyle("Heading1"));
        b.add(new Paragraph("p1", RichText.of("Body")));
        b.add(new Paragraph("h2", RichText.of("Detail")).withStyle("Heading2"));
        b.add(new Paragraph("h4", RichText.of("Deep")).withStyle("Heading4"));
        b.add(new Paragraph("h7", RichText.of("Deeper")).withStyle("Heading7"));
        b.add(new Paragraph("c1", RichText.of("Custom")).withStyle("Caption"));
        return new Document().withBlocks(b);
    }

    private static final TableOfContents.PageNumbers PAGES = new TableOfContents.PageNumbers() {
        @Override
        public int pageOf(String id) {
            return "h1".equals(id) ? 1 : 3;
        }
    };

    private static List<Paragraph> tocParagraphs(Document d) {
        List<Paragraph> out = new ArrayList<Paragraph>();
        for (Block b : d.blocks) {
            if (b instanceof Paragraph && ((Paragraph) b).style.startsWith("TOC")) {
                out.add((Paragraph) b);
            }
        }
        return out;
    }

    @Test
    void switchesParse() {
        TableOfContents t = TableOfContents.parse("TOC \\o \"2-4\" \\h \\z \\u \\n \"3-3\" \\p \"-\"");
        assertEquals(2, t.getFromLevel());
        assertEquals(4, t.getToLevel());
        assertTrue(t.isHyperlinks());
        assertTrue(t.isHideInWeb());
        assertTrue(t.isOutlineLevels());
        assertTrue(t.omitsPageNumber(3));
        assertFalse(t.omitsPageNumber(2));
        assertEquals("-", t.getSeparator());
        assertTrue(TableOfContents.isToc(" toc \\o"));
        assertFalse(TableOfContents.isToc("TOCX"));
        TableOfContents s = TableOfContents.parse("TOC \\t \"Caption,2\"");
        assertEquals(2, s.levelOf((Paragraph) sample().blocks.get(5)));
        assertEquals(0, s.levelOf((Paragraph) sample().blocks.get(0)));
    }

    @Test
    void insertListsHeadingsAnyLevelWithPagesAndLeaders() {
        Document d = TableOfContents.insert(sample(), 0, "TOC \\o \"1-9\" \\h", PAGES);
        List<Paragraph> toc = tocParagraphs(d);
        assertEquals(4, toc.size());
        assertEquals("Intro\t1", toc.get(0).plainText().replace("\ufffc", ""));
        assertEquals("Deeper\t3", toc.get(3).plainText().replace("\ufffc", ""));
        assertEquals("TOC7", toc.get(3).style);
        assertEquals('.', toc.get(0).tabs.get(0).leader);
        assertEquals("#_Toch1", toc.get(0).text.styleAt(1).link);
        assertTrue(((Paragraph) d.blocks.get(4)).bookmarks.contains("_Toch1"));
        assertTrue(TableOfContents.has(d));
        Document n = TableOfContents.insert(sample(), 0, "TOC \\o \"1-2\" \\n \"2-2\" \\p \" ~ \"", PAGES);
        List<Paragraph> t2 = tocParagraphs(n);
        assertEquals(2, t2.size());
        assertEquals("Intro ~ 1", t2.get(0).plainText().replace("\ufffc", ""));
        assertEquals("Detail", t2.get(1).plainText().replace("\ufffc", ""));
    }

    @Test
    void updateReplacesEntriesInPlace() {
        Document d = TableOfContents.insert(sample(), 0, null, null);
        assertEquals(2, tocParagraphs(d).size());
        List<Block> b = new ArrayList<Block>(d.blocks);
        b.add(new Paragraph("h3", RichText.of("Late")).withStyle("Heading3"));
        Document u = TableOfContents.update(d.withBlocks(b), PAGES);
        List<Paragraph> toc = tocParagraphs(u);
        assertEquals(3, toc.size());
        assertEquals("Late\t3", toc.get(2).plainText().replace("\ufffc", ""));
        assertTrue(u.blocks.get(0) instanceof Paragraph && ((Paragraph) u.blocks.get(0)).style.startsWith("TOC"));
    }

    @Test
    void docxRoundTripKeepsTheField() throws IOException {
        Document d = TableOfContents.insert(sample(), 0, "TOC \\o \"1-3\" \\h \\z \\u", PAGES);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        String xml = part(o.toByteArray(), "word/document.xml");
        assertTrue(xml.indexOf("fldCharType=\"begin\"") >= 0, xml);
        assertTrue(xml.indexOf("TOC \\o") >= 0, xml);
        Document r = Document.read(new ByteArrayInputStream(o.toByteArray()), Document.Format.DOCX);
        assertTrue(TableOfContents.has(r));
        List<Block> b = new ArrayList<Block>(r.blocks);
        b.add(new Paragraph("hx", RichText.of("Added")).withStyle("Heading1"));
        Document u = TableOfContents.update(r.withBlocks(b), PAGES);
        assertEquals(3, tocParagraphs(u).size());
    }

    @Test
    void docxDocPartObjTableUpdatesAndKeepsItsWrapper() throws IOException {
        String ns = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
        String body = "<w:sdt><w:sdtPr><w:docPartObj><w:docPartGallery w:val=\"Table of Contents\"/>"
                + "<w:docPartUnique/></w:docPartObj></w:sdtPr><w:sdtContent>"
                + "<w:p><w:pPr><w:pStyle w:val=\"TOC1\"/></w:pPr><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r>"
                + "<w:r><w:instrText xml:space=\"preserve\"> TOC \\o \"1-3\" \\h \\z \\u </w:instrText></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>Old\t9</w:t></w:r></w:p>"
                + "<w:p><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p></w:sdtContent></w:sdt>"
                + "<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr><w:r><w:t>Fresh</w:t></w:r></w:p>";
        Document r = DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"},
                new String[] {"<w:document" + ns + "><w:body>" + body + "</w:body></w:document>"}));
        Document u = TableOfContents.update(r, PAGES);
        List<Paragraph> toc = tocParagraphs(u);
        assertEquals(1, toc.size());
        assertEquals("Fresh\t3", toc.get(0).plainText().replace("\ufffc", ""));
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        u.write(o, Document.Format.DOCX);
        String xml = part(o.toByteArray(), "word/document.xml");
        assertTrue(xml.indexOf("Table of Contents") >= 0, xml);
        assertTrue(xml.indexOf("TOC \\o") >= 0, xml);
    }

    @Test
    void odtRoundTripIsATableOfContent() throws IOException {
        Document d = TableOfContents.insert(sample(), 0, "TOC \\o \"1-2\"", PAGES);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.ODT);
        String xml = part(o.toByteArray(), "content.xml");
        assertTrue(xml.indexOf("<text:table-of-content ") >= 0, xml);
        assertTrue(xml.indexOf("text:outline-level=\"2\"") >= 0, xml);
        Document r = Document.read(new ByteArrayInputStream(o.toByteArray()), Document.Format.ODT);
        assertTrue(TableOfContents.has(r));
        assertEquals(2, tocParagraphs(TableOfContents.update(r, PAGES)).size());
    }

    @Test
    void odtWritesTheStyleListAsIndexSourceStyles() throws IOException {
        Document d = TableOfContents.insert(sample(), 0, "TOC \\o \"1-2\" \\t \"Heading 1,3,Title,1\"", PAGES);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.ODT);
        String xml = part(o.toByteArray(), "content.xml");
        assertTrue(xml.indexOf("text:use-index-source-styles=\"true\"") >= 0, xml);
        assertTrue(xml.indexOf("<text:index-source-styles text:outline-level=\"3\">"
                + "<text:index-source-style text:style-name=\"Heading_20_1\"/></text:index-source-styles>") >= 0, xml);
        assertTrue(xml.indexOf("<text:index-source-styles text:outline-level=\"1\">"
                + "<text:index-source-style text:style-name=\"Title\"/>") >= 0, xml);
    }

    static String part(byte[] zip, String name) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (name.equals(e.getName())) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        return null;
    }
}
