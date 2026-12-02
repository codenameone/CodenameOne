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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Odd and even pages turned on with no even header (even pages print bare), and simple
/// fields, which a save writes back as simple fields.
class DocxEvenOddAndSimpleFieldTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
    private static final String WML = "application/vnd.openxmlformats-officedocument.wordprocessingml.";

    private static byte[] source(String bodyXml, String sectRefs, boolean header) throws IOException {
        String ct = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/word/document.xml\" ContentType=\"" + WML + "document.main+xml\"/>"
                + "<Override PartName=\"/word/settings.xml\" ContentType=\"" + WML + "settings+xml\"/>"
                + "<Override PartName=\"/word/header1.xml\" ContentType=\"" + WML + "header+xml\"/></Types>";
        String root = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"" + REL + "officeDocument\" Target=\"word/document.xml\"/>"
                + "</Relationships>";
        String body = "<w:document" + NS + "><w:body>" + bodyXml + "<w:sectPr>" + sectRefs
                + "</w:sectPr></w:body></w:document>";
        String rels = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId2\" Type=\"" + REL + "header\" Target=\"header1.xml\"/>"
                + "<Relationship Id=\"rId3\" Type=\"" + REL + "settings\" Target=\"settings.xml\"/>"
                + "</Relationships>";
        String settings = "<w:settings" + NS + "><w:evenAndOddHeaders/></w:settings>";
        String hdr = "<w:hdr" + NS + "><w:p><w:r><w:t>" + (header ? "Odd" : "") + "</w:t></w:r></w:p></w:hdr>";
        return DocxFormatTest.zip(new String[] {"[Content_Types].xml", "_rels/.rels",
            "word/document.xml", "word/_rels/document.xml.rels", "word/settings.xml",
            "word/header1.xml"}, new String[] {ct, root, body, rels, settings, hdr});
    }

    private static String part(byte[] zip, String name) throws IOException {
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

    private static byte[] save(Document d) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        return o.toByteArray();
    }

    @Test
    void oddAndEvenWithoutEvenHeaderLeavesEvenPagesBare() throws IOException {
        Document d = DocxFormatTest.read(source("<w:p><w:r><w:t>Body</w:t></w:r></w:p>",
                "<w:headerReference w:type=\"default\" r:id=\"rId2\"/>", true));
        HeaderFooters h = d.headerFooters();
        assertNotNull(h.evenHeader, "the even header is modelled");
        assertTrue(h.evenHeader.isEmpty(), "and blank");
        assertEquals(1, h.header.size());
        byte[] out = save(d);
        assertTrue(part(out, "word/settings.xml").indexOf("<w:evenAndOddHeaders/>") >= 0);
        assertTrue(part(out, "word/document.xml").indexOf("w:type=\"even\"") >= 0);
        HeaderFooters again = DocxFormatTest.read(out).headerFooters();
        assertNotNull(again.evenHeader);
        for (Block b : again.evenHeader) {
            // the written part holds the one empty paragraph a header needs
            assertTrue(b instanceof Paragraph && ((Paragraph) b).plainText().length() == 0,
                    "a second read sees the same bare even pages");
        }
        Document odt = DocxFormatTest.read(out);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        odt.write(o, Document.Format.ODT);
        assertTrue(part(o.toByteArray(), "styles.xml").indexOf("header-left") >= 0,
                "the OpenDocument master page has a (blank) left header");
    }

    @Test
    void evenPartsEqualToTheDefaultKeepTheSettingAndShowTheSameHeader() throws IOException {
        Document d = DocxFormatTest.read(source("<w:p><w:r><w:t>Body</w:t></w:r></w:p>",
                "<w:headerReference w:type=\"even\" r:id=\"rId2\"/>"
                + "<w:headerReference w:type=\"default\" r:id=\"rId2\"/>", true));
        byte[] out = save(d);
        assertTrue(part(out, "word/settings.xml").indexOf("<w:evenAndOddHeaders/>") >= 0);
        assertTrue(part(out, "word/document.xml").indexOf("w:type=\"even\"") >= 0);
        HeaderFooters again = DocxFormatTest.read(out).headerFooters();
        assertEquals("Odd", ((Paragraph) again.headerFor(false, true).get(0)).plainText());
    }

    @Test
    void blankFurnitureKeepsTheSettingOnlyWhileBlank() throws IOException {
        Document d = DocxFormatTest.read(source("<w:p><w:r><w:t>Body</w:t></w:r></w:p>", "", false));
        assertTrue(part(save(d), "word/settings.xml").indexOf("<w:evenAndOddHeaders/>") >= 0);
    }

    @Test
    void simpleFieldStaysSimpleWithItsCurrentValues() throws IOException {
        Document d = DocxFormatTest.read(source("<w:p><w:r><w:t>Figure </w:t></w:r>"
                + "<w:fldSimple w:instr=\" SEQ Figure \\* ARABIC \"><w:r><w:t>1</w:t></w:r></w:fldSimple></w:p>",
                "", false));
        String doc = part(save(d), "word/document.xml");
        assertTrue(doc.indexOf("<w:fldSimple w:instr=\"SEQ Figure \\* ARABIC\">") >= 0, doc);
        assertTrue(doc.indexOf("<w:t>1</w:t></w:r></w:fldSimple>") >= 0, doc);
        assertTrue(doc.indexOf("fldChar") < 0, "not rewritten as a complex field");
        Field f = new Field("SEQ Table", "2", false).withDocxSimple(true).withResult("3");
        assertTrue(f.docxSimple, "an updated result is still written as a simple field");
        assertTrue(f.withInstruction("SEQ Other").docxSimple);
    }
}
