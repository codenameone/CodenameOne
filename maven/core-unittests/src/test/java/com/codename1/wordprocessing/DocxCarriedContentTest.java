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

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Source content a save carries with its real formatting: a content control around a section
/// break, the runs inside an inline content control, and a comment holding a table.
class DocxCarriedContentTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";
    private static final String RELS = "<Relationships xmlns=\"r\"><Relationship Id=\"rId2\" "
            + "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/comments\" "
            + "Target=\"comments.xml\"/></Relationships>";

    private static String saved(Document d, String name) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(o.toByteArray()));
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

    private static Document body(String body) throws IOException {
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"},
                new String[] {"<w:document" + NS + "><w:body>" + body + "</w:body></w:document>"}));
    }

    @Test
    void contentControlOverASectionBreakEndsAtTheSectionsLastBlock() throws IOException {
        String doc = saved(body("<w:sdt><w:sdtPr><w:tag w:val=\"span\"/></w:sdtPr><w:sdtContent>"
                + "<w:p><w:r><w:t>One</w:t></w:r></w:p>"
                + "<w:p><w:pPr><w:sectPr><w:pgSz w:w=\"15840\" w:h=\"12240\" w:orient=\"landscape\"/></w:sectPr></w:pPr>"
                + "<w:r><w:t>Two</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>Three</w:t></w:r></w:p></w:sdtContent></w:sdt>"
                + "<w:p><w:r><w:t>After</w:t></w:r></w:p><w:sectPr><w:pgSz w:w=\"12240\" w:h=\"15840\"/></w:sectPr>"),
                "word/document.xml");
        int tag = doc.indexOf("w:val=\"span\"");
        assertTrue(tag >= 0, doc);
        int end = doc.indexOf("</w:sdtContent>", tag);
        int two = doc.indexOf(">Two<");
        int three = doc.indexOf(">Three<");
        assertTrue(end > two && two > tag, "the control keeps the first section's blocks: " + doc);
        assertTrue(three > end, "and ends before the next section: " + doc);
    }

    @Test
    void inlineControlRunsKeepTheirFormattingWhileUnedited() throws IOException {
        Document d = body("<w:p><w:sdt><w:sdtPr><w:tag w:val=\"t\"/><w:text/></w:sdtPr><w:sdtContent>"
                + "<w:r><w:rPr><w:lang w:val=\"fr-FR\"/></w:rPr><w:t>Bonjour</w:t></w:r>"
                + "</w:sdtContent></w:sdt></w:p>");
        String doc = saved(d, "word/document.xml");
        assertTrue(doc.indexOf("<w:lang w:val=\"fr-FR\"/>") >= 0, doc);
        assertEquals(1, count(doc, ">Bonjour<"), doc);
    }

    @Test
    void aRunLanguageWithEastAsianAndBidiRoundTripsOnce() throws IOException {
        String lang = "<w:lang w:val=\"fr-FR\" w:eastAsia=\"ja-JP\" w:bidi=\"ar-SA\"/>";
        Document d = body("<w:p><w:r><w:rPr>" + lang + "</w:rPr><w:t>Bonjour</w:t></w:r></w:p>"
                + "<w:p><w:r><w:rPr><w:lang w:eastAsia=\"zh-CN\"/></w:rPr><w:t>Ni</w:t></w:r></w:p>");
        String doc = saved(d, "word/document.xml");
        assertEquals(1, count(doc, lang), doc);
        assertEquals(1, count(doc, "<w:lang w:eastAsia=\"zh-CN\"/>"), doc);
        assertEquals(2, count(doc, "<w:lang "), "no second lang element: " + doc);
    }

    @Test
    void aRunGivenAnotherLanguageWritesItAndKeepsTheOtherScripts() {
        String carried = "<w:b/><w:lang w:val=\"fr-FR\" w:eastAsia=\"ja-JP\" w:bidi=\"ar-SA\"/>";
        assertEquals(carried, DocxWriter.languageReconciled(carried, "fr-FR"));
        assertEquals("<w:b/><w:lang w:val=\"de-DE\" w:eastAsia=\"ja-JP\" w:bidi=\"ar-SA\"/>",
                DocxWriter.languageReconciled(carried, "de-DE"));
        assertEquals("<w:b/><w:lang w:eastAsia=\"ja-JP\" w:bidi=\"ar-SA\"/>",
                DocxWriter.languageReconciled(carried, ""));
        assertEquals("<w:b/>", DocxWriter.languageReconciled("<w:b/><w:lang w:val=\"fr-FR\"/>", ""));
        assertEquals("<w:lang w:val=\"de-DE\" w:eastAsia=\"zh-CN\"/>",
                DocxWriter.languageReconciled("<w:lang w:eastAsia=\"zh-CN\"/>", "de-DE"));
    }

    @Test
    void anEditedRunLanguageIsSavedNotTheStaleOne() throws IOException {
        Document d = body("<w:p><w:r><w:rPr><w:lang w:val=\"fr-FR\" w:eastAsia=\"ja-JP\"/></w:rPr>"
                + "<w:t>Bonjour</w:t></w:r></w:p>");
        Paragraph p = (Paragraph) d.get(0);
        TextStyle read = p.text.runStyle(0);
        assertEquals("fr-FR", read.getLanguage());
        d = d.withBlock(0, p.withText(RichText.of("Hallo", read.withLanguage("de-DE"))));
        String doc = saved(d, "word/document.xml");
        assertTrue(doc.indexOf("<w:lang w:val=\"de-DE\" w:eastAsia=\"ja-JP\"/>") >= 0, doc);
        assertTrue(doc.indexOf("fr-FR") < 0, doc);
    }

    @Test
    void aDefaultTypingEveryXmlFileDoesNotReportTheContentTypesAsLost() throws IOException {
        String ct = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"xml\" ContentType=\"application/vnd.openxmlformats-"
                + "officedocument.wordprocessingml.document.main+xml\"/><Default Extension=\"rels\" "
                + "ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/></Types>";
        String rels = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/"
                + "relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/"
                + "officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
                + "</Relationships>";
        String body = "<w:document" + NS + "><w:body><w:p><w:r><w:t>Hi</w:t></w:r></w:p></w:body>"
                + "</w:document>";
        byte[] src = DocxFormatTest.zip(new String[] {"[Content_Types].xml", "_rels/.rels",
                "word/document.xml"}, new String[] {ct, rels, body});
        Document d = DocxFormatTest.read(src);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        String labels = String.valueOf(com.codename1.impl.office.PackagePassthrough.losses(src,
                o.toByteArray()));
        assertTrue(labels.indexOf("Types") < 0 && labels.indexOf("Default") < 0, labels);
    }

    @Test
    void anEditedControlFallsBackToItsText() {
        ContentControl read = new ContentControl(ContentControl.PLAIN_TEXT, "t", "", "Bonjour")
                .withSourceProps("<w:sdtPr/>", null).withSourceContent("<w:sdtContent>X</w:sdtContent>");
        assertNotNull(read.sourceContentMarkup());
        assertNull(read.withText("Salut").sourceContentMarkup());
        assertNull(read.withProperties("other", "", "").sourceContentMarkup());
    }

    @Test
    void aCommentHoldingATableKeepsItsRunFormatting() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:commentRangeStart w:id=\"0\"/><w:r>"
                + "<w:t>Hi</w:t></w:r><w:commentRangeEnd w:id=\"0\"/><w:r><w:commentReference w:id=\"0\"/>"
                + "</w:r></w:p></w:body></w:document>";
        String comments = "<w:comments" + NS + "><w:comment w:id=\"0\" w:author=\"A\">"
                + "<w:tbl><w:tr><w:tc><w:p><w:r><w:t>Cell</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"
                + "<w:p><w:r><w:rPr><w:lang w:val=\"de-DE\"/></w:rPr><w:t>Text</w:t></w:r></w:p>"
                + "</w:comment></w:comments>";
        Document d = DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml",
                "word/_rels/document.xml.rels", "word/comments.xml"}, new String[] {body, RELS, comments}));
        String out = saved(d, "word/comments.xml");
        assertNotNull(out);
        assertTrue(out.indexOf("<w:lang w:val=\"de-DE\"/>") >= 0, out);
        assertTrue(out.indexOf("<w:tbl>") >= 0 && out.indexOf(">Cell<") >= 0, out);
        assertTrue(out.indexOf("w14:paraId=") > out.indexOf(">Cell<"), "the id goes on the last paragraph: " + out);
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }
}
