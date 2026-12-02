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

import com.codename1.impl.office.PackagePassthrough;
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Editing permission ranges are carried as marks anchored to paragraphs, and a core
/// properties part written in the default namespace keeps its creation date.
class DocxPermissionsAndCoreTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
    private static final String WML = "application/vnd.openxmlformats-officedocument.wordprocessingml.";

    private static byte[] source(String bodyXml, String core) throws IOException {
        String ct = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/word/document.xml\" ContentType=\"" + WML + "document.main+xml\"/>"
                + "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>"
                + "</Types>";
        String root = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"" + REL + "officeDocument\" Target=\"word/document.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/"
                + "metadata/core-properties\" Target=\"docProps/core.xml\"/></Relationships>";
        String body = "<w:document" + NS + "><w:body>" + bodyXml + "</w:body></w:document>";
        return DocxFormatTest.zip(new String[] {"[Content_Types].xml", "_rels/.rels", "word/document.xml",
            "docProps/core.xml"}, new String[] {ct, root, body, core});
    }

    private static final String CORE = "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/"
            + "package/2006/metadata/core-properties\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\">"
            + "<dc:title>T</dc:title></cp:coreProperties>";

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    void aRangeOverTwoParagraphsComesBackWithItsEditor() throws IOException {
        Document d = DocxFormatTest.read(source("<w:p><w:r><w:t>Locked</w:t></w:r></w:p>"
                + "<w:permStart w:id=\"7\" w:edGrp=\"everyone\"/>"
                + "<w:p><w:r><w:t>Open</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>Open too</w:t></w:r><w:permEnd w:id=\"7\"/></w:p>"
                + "<w:p><w:permStart w:id=\"8\" w:ed=\"a@b.c\"/><w:r><w:t>Mine</w:t></w:r></w:p>"
                + "<w:permEnd w:id=\"8\"/>", CORE));
        String doc = DocxWidowControlTest.part(DocxWidowControlTest.save(d, Document.Format.DOCX),
                "word/document.xml");
        int start = doc.indexOf("<w:permStart w:id=\"7\" w:edGrp=\"everyone\"/>");
        assertTrue(start > doc.indexOf("Locked") && start < doc.indexOf(">Open<"), doc);
        assertTrue(doc.indexOf("<w:permEnd w:id=\"7\"/>") > doc.indexOf("Open too"), doc);
        assertTrue(doc.indexOf("<w:permStart w:id=\"8\" w:ed=\"a@b.c\"/>") < doc.indexOf("Mine"), doc);
        assertTrue(doc.indexOf("<w:permEnd w:id=\"8\"/>") > doc.indexOf("Mine"), doc);
    }

    @Test
    void aCopiedParagraphNeverRepeatsARange() throws IOException {
        Document d = DocxFormatTest.read(source("<w:p><w:permStart w:id=\"3\" w:edGrp=\"everyone\"/>"
                + "<w:r><w:t>Twice</w:t></w:r><w:permEnd w:id=\"3\"/></w:p>", CORE));
        List<Block> blocks = new ArrayList<Block>(d.blocks);
        blocks.add(blocks.get(0));
        Document twice = d.withBlocks(blocks);
        String doc = DocxWidowControlTest.part(DocxWidowControlTest.save(twice, Document.Format.DOCX),
                "word/document.xml");
        assertEquals(1, count(doc, "<w:permStart"), doc);
        assertEquals(1, count(doc, "<w:permEnd"), doc);
    }

    @Test
    void aDefaultNamespaceCorePartKeepsItsCreationDate() throws IOException {
        String core = "<coreProperties xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms="
                + "\"http://purl.org/dc/terms/\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" "
                + "xmlns=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\">"
                + "<dc:title /><dc:creator>R.G.</dc:creator><revision>8</revision>"
                + "<dcterms:created xsi:type=\"dcterms:W3CDTF\">2012-07-31T18:18:00Z</dcterms:created>"
                + "</coreProperties>";
        byte[] src = source("<w:p><w:r><w:t>x</w:t></w:r></w:p>", core);
        Document d = DocxFormatTest.read(src);
        String out = DocxWidowControlTest.part(PackagePassthrough.carry(src,
                DocxWidowControlTest.save(d, Document.Format.DOCX)), "docProps/core.xml");
        assertTrue(out.indexOf("<dcterms:created xsi:type=\"dcterms:W3CDTF\">2012-07-31T18:18:00Z"
                + "</dcterms:created>") >= 0, out);
        assertTrue(out.indexOf("<dc:creator>R.G.</dc:creator>") >= 0, out);
        assertTrue(out.indexOf("xmlns:dcterms=") >= 0 && out.indexOf("<cp:") < 0, out);
        assertEquals(1, count(out, "<dc:title"), out);
    }
}
