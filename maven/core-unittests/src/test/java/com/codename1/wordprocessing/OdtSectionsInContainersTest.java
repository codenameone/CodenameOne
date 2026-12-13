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

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Sections survive an OpenDocument save where they are not between body paragraphs: a kept
/// section inside a note, and a page section before the first paragraph. A note paragraph
/// naming a master page starts no section.
class OdtSectionsInContainersTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\"";

    private static Document odt(String body) throws IOException {
        String content = "<office:document-content" + NS + "><office:automatic-styles>"
                + "<style:style style:name=\"PM\" style:family=\"paragraph\" style:master-page-name=\"Standard\"/>"
                + "</office:automatic-styles><office:body><office:text>" + body
                + "</office:text></office:body></office:document-content>";
        String styles = "<office:document-styles" + NS + "><office:automatic-styles>"
                + "<style:page-layout style:name=\"pm1\"><style:page-layout-properties"
                + " fo:page-width=\"21cm\" fo:page-height=\"29.7cm\"/></style:page-layout>"
                + "</office:automatic-styles><office:master-styles><style:master-page style:name=\"Standard\""
                + " style:page-layout-name=\"pm1\"/></office:master-styles></office:document-styles>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "content.xml", content.getBytes("UTF-8"));
        put(zip, "styles.xml", styles.getBytes("UTF-8"));
        zip.finish();
        return Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.ODT);
    }

    private static void put(com.codename1.io.zip.ZipArchiveOutputStream zip, String name, byte[] b)
            throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(b, 0, b.length);
        zip.closeEntry();
    }

    private static Document again(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.ODT);
    }

    @Test
    void sectionInsideANoteSurvives() throws IOException {
        Document d = odt("<text:p>Body<text:note text:id=\"n1\" text:note-class=\"endnote\">"
                + "<text:note-citation>1</text:note-citation><text:note-body><text:p>Note</text:p>"
                + "<text:section text:name=\"Inner\"><text:p>Kept</text:p></text:section>"
                + "</text:note-body></text:note></text:p>");
        int before = LibreOfficeCorpusTest.counts(d)[7];
        assertEquals(true, before > 0, "the section in the note is read");
        Document back = again(d);
        assertEquals(before, LibreOfficeCorpusTest.counts(back)[7]);
        assertEquals(d.plainText(), back.plainText());
    }

    @Test
    void notesNamingAMasterPageStartNoSection() throws IOException {
        Document d = odt("<text:p>Body<text:note text:id=\"n1\" text:note-class=\"footnote\">"
                + "<text:note-citation>1</text:note-citation><text:note-body>"
                + "<text:p text:style-name=\"PM\">Note</text:p></text:note-body></text:note></text:p>");
        assertEquals(0, LibreOfficeCorpusTest.counts(d)[7]);
    }

    @Test
    void mergedAwayCellKeepsItsParagraphs() throws IOException {
        List<Block> blocks = new ArrayList<Block>();
        List<Table.Merge> merges = new ArrayList<Table.Merge>();
        merges.add(new Table.Merge(0, 0, 2, 1));
        Table t = Table.ofText("t1", new String[][] {{"Top"}, {"Hidden"}}).withMerges(merges);
        blocks.add(t);
        Document back = again(new Document(blocks, PageSpec.A4, null, 10));
        Table read = (Table) back.blocks.get(0);
        assertEquals(1, read.cell(1, 0).size());
        assertEquals("Hidden", ((Paragraph) read.cell(1, 0).get(0)).text.toString());
    }

    @Test
    void pageSectionBeforeTheFirstParagraphSurvives() throws IOException {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new SectionBreak("s1", PageSpec.LETTER, true));
        blocks.add(new Paragraph("p1", RichText.of("After")));
        Document d = new Document(blocks, PageSpec.A4, null, 10);
        Document back = again(d);
        assertEquals(1, LibreOfficeCorpusTest.counts(back)[7]);
        assertEquals("After", back.plainText().trim());
    }
}
