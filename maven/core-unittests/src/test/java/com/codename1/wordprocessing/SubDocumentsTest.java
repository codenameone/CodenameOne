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
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Master documents: OpenDocument linked sections (text:section-source, .odm), Word's w:subDoc,
/// and updating, unlinking and missing sub-documents, on synthetic files.
class SubDocumentsTest extends UITestBase {
    private static Paragraph heading(String id, int level, String text) {
        return new Paragraph(id, RichText.of(text)).withStyle("Heading" + level);
    }

    private static Document master() {
        List<Block> b = new ArrayList<Block>();
        b.add(heading("h0", 1, "Introduction"));
        b.add(new Paragraph("a", RichText.of("Before")));
        b.add(new SectionBreak("s1", PageSpec.A4, false).withSection("Chapter1", false, false, null, null));
        b.add(new Paragraph("b", RichText.of("Inside")));
        b.add(new SectionBreak("s2", PageSpec.A4, false));
        b.add(new Paragraph("c", RichText.of("After")));
        return new Document(b, PageSpec.A4, "Book", 100);
    }

    private static Document chapter() {
        List<Block> b = new ArrayList<Block>();
        b.add(heading("x1", 1, "Chapter A"));
        b.add(new Paragraph("x2", RichText.of("Body of A")));
        b.add(heading("x3", 2, "Section A.1"));
        return new Document(b, PageSpec.A4, "A", 10);
    }

    private static byte[] save(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, f);
        return o.toByteArray();
    }

    /// The package with `part` replaced (or added) and the mimetype replaced when given.
    private static byte[] repack(byte[] zip, String part, String content) throws IOException {
        ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip));
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream out = new ZipOutputStream(bo);
        boolean seen = false;
        for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                b.write(buf, 0, n);
            }
            byte[] data = b.toByteArray();
            if (e.getName().equals(part)) {
                data = content.getBytes("UTF-8");
                seen = true;
            }
            out.putNextEntry(new ZipEntry(e.getName()));
            out.write(data);
            out.closeEntry();
        }
        if (!seen) {
            out.putNextEntry(new ZipEntry(part));
            out.write(content.getBytes("UTF-8"));
            out.closeEntry();
        }
        out.close();
        return bo.toByteArray();
    }

    /// An OpenDocument master as LibreOffice writes one: the section links its file.
    private static byte[] linkedOdt(boolean asMaster) throws IOException {
        byte[] b = save(master(), Document.Format.ODT);
        String xml = TableOfContentsTest.part(b, "content.xml");
        int at = xml.indexOf("text:name=\"Chapter1\"");
        int gt = xml.indexOf('>', at) + 1;
        xml = xml.substring(0, gt) + "<text:section-source xlink:href=\"../chapters/ch1.odt\""
                + " text:filter-name=\"writer8\"/>" + xml.substring(gt);
        b = repack(b, "content.xml", xml);
        return asMaster ? repack(b, "mimetype", "application/vnd.oasis.opendocument.text-master") : b;
    }

    private static Document includeMaster() {
        Field f = new Field("INCLUDETEXT \"C:\\\\docs\\\\sub.docx\" part \\! ", "Cached", false);
        RichText t = RichText.of("Intro ").insert(6, RichText.of(f, TextStyle.DEFAULT));
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p", t));
        return new Document(b, PageSpec.A4, "Master", 10);
    }

    @Test
    void includeTextFieldNamesItsFileAndBookmarkAndKeepsItsResultThroughDocx() throws IOException {
        List<SubDocuments.Include> in = SubDocuments.includes(includeMaster());
        assertEquals(1, in.size());
        assertEquals("C:\\docs\\sub.docx", in.get(0).source);
        assertEquals("part", in.get(0).bookmark);
        Document back = Document.read(new ByteArrayInputStream(save(includeMaster(), Document.Format.DOCX)),
                Document.Format.DOCX);
        in = SubDocuments.includes(back);
        assertEquals(1, in.size(), "the field is written back as a field");
        assertEquals("Cached", in.get(0).field.result, "with its cached result");
        assertEquals("part", in.get(0).bookmark);
    }

    @Test
    void includeTextUpdatesFromTheBookmarkAndUnlinksToText() throws IOException {
        final String xml = "<w:document xmlns:w=\"w\"><w:body><w:p><w:r><w:t>Other</w:t></w:r></w:p>"
                + "<w:p><w:bookmarkStart w:id=\"0\" w:name=\"part\"/><w:r><w:t>Fresh text</w:t></w:r>"
                + "<w:bookmarkEnd w:id=\"0\"/></w:p></w:body></w:document>";
        final List<String> asked = new ArrayList<String>();
        SubDocuments.Loader loader = new SubDocuments.Loader() {
            public Document load(String source) throws IOException {
                asked.add(source);
                return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"}, new String[] {xml}));
            }
        };
        Document d = includeMaster();
        Document u = SubDocuments.update(d, SubDocuments.includes(d).get(0), loader);
        assertEquals("C:\\docs\\sub.docx", asked.get(0));
        SubDocuments.Include in = SubDocuments.includes(u).get(0);
        assertEquals("Fresh text", in.field.result, "only the bookmarked text is included");
        Document plain = SubDocuments.unlink(u, in);
        assertTrue(SubDocuments.includes(plain).isEmpty());
        assertEquals("Intro Fresh text", ((Paragraph) plain.blocks.get(0)).plainText());
        Document locked = new Document(java.util.Collections.<Block>singletonList(new Paragraph("p",
                RichText.of(SubDocuments.includes(d).get(0).field.withLocked(true), TextStyle.DEFAULT))),
                PageSpec.A4, "Master", 10);
        assertSame(locked, SubDocuments.update(locked, SubDocuments.includes(locked).get(0), loader),
                "a locked field keeps its result");
    }

    @Test
    void odtLinkedSectionIsReadLockedAndWrittenBack() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(linkedOdt(false)), Document.Format.ODT);
        List<SubDocuments.Link> links = SubDocuments.list(d);
        assertEquals(1, links.size());
        SubDocuments.Link l = links.get(0);
        assertEquals("../chapters/ch1.odt", l.source);
        assertEquals("ch1.odt", l.fileName());
        assertEquals("Chapter1", l.name);
        String inside = d.blocks.get(l.start + 1).id();
        assertEquals("Inside", ((Paragraph) d.blocks.get(l.start + 1)).text.plainText());
        assertTrue(new DocumentModel(d).isProtected(inside));
        String xml = TableOfContentsTest.part(save(d, Document.Format.ODT), "content.xml");
        assertTrue(xml.indexOf("<text:section-source xlink:href=\"../chapters/ch1.odt\"") > 0, xml);
        assertEquals(1, xml.split("text:section-source").length - 1, xml);
    }

    @Test
    void odmStaysAMasterDocument() throws IOException {
        assertEquals(Document.Format.ODT, Document.Format.forFileName("book.odm"));
        Document d = Document.read(new ByteArrayInputStream(linkedOdt(true)), Document.Format.ODT);
        byte[] out = save(d.withTitle("Edited"), Document.Format.ODT);
        assertEquals("application/vnd.oasis.opendocument.text-master",
                TableOfContentsTest.part(out, "mimetype"));
        assertTrue(TableOfContentsTest.part(out, "META-INF/manifest.xml")
                .indexOf("opendocument.text-master") > 0);
        assertEquals("application/vnd.oasis.opendocument.text",
                TableOfContentsTest.part(save(master(), Document.Format.ODT), "mimetype"));
    }

    @Test
    void docxSubDocIsReadAsAPlaceholderAndWrittenAsALink() throws IOException {
        byte[] b = save(master(), Document.Format.DOCX);
        String body = TableOfContentsTest.part(b, "word/document.xml");
        int at = body.indexOf("<w:body>") + "<w:body>".length();
        body = body.substring(0, at) + "<w:p><w:subDoc r:id=\"rIdSub9\"/></w:p>" + body.substring(at);
        String rels = TableOfContentsTest.part(b, "word/_rels/document.xml.rels");
        rels = rels.replace("</Relationships>", "<Relationship Id=\"rIdSub9\" Type=\"http://schemas."
                + "openxmlformats.org/officeDocument/2006/relationships/subDocument\""
                + " Target=\"file:///C:/book/chapter1.docx\" TargetMode=\"External\"/></Relationships>");
        b = repack(repack(b, "word/document.xml", body), "word/_rels/document.xml.rels", rels);
        Document d = Document.read(new ByteArrayInputStream(b), Document.Format.DOCX);
        List<SubDocuments.Link> links = SubDocuments.list(d);
        assertEquals(1, links.size());
        assertEquals("file:///C:/book/chapter1.docx", links.get(0).source);
        assertEquals("[Sub-document: chapter1.docx]",
                ((Paragraph) d.blocks.get(links.get(0).start + 1)).text.plainText());
        d = SubDocuments.update(d, links.get(0), chapter());
        byte[] out = save(d, Document.Format.DOCX);
        String xml = TableOfContentsTest.part(out, "word/document.xml");
        assertTrue(xml.indexOf("<w:subDoc r:id=\"") > 0, xml);
        assertTrue(xml.indexOf("Chapter A") < 0, "Word keeps no copy of a sub-document");
        String outRels = TableOfContentsTest.part(out, "word/_rels/document.xml.rels");
        assertTrue(outRels.indexOf("relationships/subDocument\" Target=\"file:///C:/book/chapter1.docx\""
                + " TargetMode=\"External\"") > 0, outRels);
        Document back = Document.read(new ByteArrayInputStream(out), Document.Format.DOCX);
        assertEquals(1, SubDocuments.list(back).size());
    }

    @Test
    void updateShowsTheFileAndChaptersContinueAcrossSubDocuments() throws IOException {
        Document d = SubDocuments.insert(master(), 2, "ch2.odt", null);
        d = SubDocuments.insert(d, d.blocks.size(), "missing.odt", null);
        assertEquals(2, SubDocuments.list(d).size());
        Document updated = SubDocuments.updateAll(d, source -> {
            if ("ch2.odt".equals(source)) {
                return chapter();
            }
            throw new IOException("no such file " + source);
        });
        List<SubDocuments.Link> links = SubDocuments.list(updated);
        assertEquals(2, links.size());
        assertEquals("ch2.odt", links.get(0).source);
        List<Paragraph> chapters = SubDocuments.chapters(updated, links.get(0));
        assertEquals(2, chapters.size());
        assertEquals("Chapter A", chapters.get(0).text.plainText());
        // the missing file keeps its link and what it showed
        assertEquals("[Sub-document: missing.odt]",
                ((Paragraph) updated.blocks.get(links.get(1).start + 1)).text.plainText());
        // the table of contents and heading levels run through the sub-document in order
        List<String> toc = new ArrayList<String>();
        TableOfContents t = TableOfContents.parse(TableOfContents.DEFAULT_INSTRUCTION);
        for (Block b : updated.blocks) {
            if (b instanceof Paragraph && t.levelOf((Paragraph) b) > 0) {
                toc.add(((Paragraph) b).text.plainText());
            }
        }
        assertEquals("[Introduction, Chapter A, Section A.1]", toc.toString());
        // imported blocks get ids of the master's own, never the file's
        for (Paragraph p : chapters) {
            assertFalse(p.id.startsWith("x"), p.id);
        }
        // locked until unlinked
        String chapterId = chapters.get(0).id;
        assertTrue(new DocumentModel(updated).isProtected(chapterId));
        Document unlinked = SubDocuments.unlink(updated, links.get(0));
        assertEquals(1, SubDocuments.list(unlinked).size());
        assertFalse(new DocumentModel(unlinked).isProtected(chapterId));
        assertTrue(unlinked.plainText().indexOf("Chapter A") >= 0);
        assertEquals(updated.blocks.size() - 2, unlinked.blocks.size());
        // a file that cannot be read leaves the document as it is
        assertSame(d, SubDocuments.update(d, SubDocuments.list(d).get(1), source -> null));
    }

    @Test
    void insertedSubDocumentIsSavedAsALinkInBothFormats() throws IOException {
        Document d = SubDocuments.insert(master(), 0, "parts/ch3.odt", chapter());
        String odt = TableOfContentsTest.part(save(d, Document.Format.ODT), "content.xml");
        assertTrue(odt.indexOf("<text:section-source xlink:href=\"parts/ch3.odt\"") > 0, odt);
        Document back = Document.read(new ByteArrayInputStream(save(d, Document.Format.ODT)),
                Document.Format.ODT);
        assertEquals(1, SubDocuments.list(back).size());
        assertTrue(back.plainText().indexOf("Chapter A") >= 0);
        assertNotNull(SubDocuments.at(back, SubDocuments.list(back).get(0).start + 1));
        String docx = TableOfContentsTest.part(save(d, Document.Format.DOCX), "word/document.xml");
        assertTrue(docx.indexOf("<w:subDoc ") > 0, docx);
    }
}
