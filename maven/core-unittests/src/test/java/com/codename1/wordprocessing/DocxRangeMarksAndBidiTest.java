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

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// Custom XML range marks, empty hyperlinks and bidirectional embedding ranges survive a
/// round trip.
class DocxRangeMarksAndBidiTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
    private static final String WML = "application/vnd.openxmlformats-officedocument.wordprocessingml.";

    private static String roundTrip(String bodyXml) throws IOException {
        String ct = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/word/document.xml\" ContentType=\"" + WML + "document.main+xml\"/>"
                + "</Types>";
        String root = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"" + REL + "officeDocument\" Target=\"word/document.xml\"/>"
                + "</Relationships>";
        String body = "<w:document" + NS + "><w:body>" + bodyXml + "</w:body></w:document>";
        Document d = DocxFormatTest.read(DocxFormatTest.zip(new String[] {"[Content_Types].xml",
            "_rels/.rels", "word/document.xml"}, new String[] {ct, root, body}));
        return DocxWidowControlTest.part(DocxWidowControlTest.save(d, Document.Format.DOCX),
                "word/document.xml");
    }

    @Test
    void customXmlRangeMarksComeBackPaired() throws IOException {
        String doc = roundTrip("<w:customXmlMoveFromRangeStart w:id=\"4\" w:author=\"A\"/>"
                + "<w:p><w:r><w:t>Moved</w:t></w:r></w:p>"
                + "<w:customXmlMoveFromRangeEnd w:id=\"4\"/>"
                + "<w:p><w:r><w:t>After</w:t></w:r></w:p>");
        int start = doc.indexOf("<w:customXmlMoveFromRangeStart w:id=\"4\" w:author=\"A\"/>");
        int end = doc.indexOf("<w:customXmlMoveFromRangeEnd w:id=\"4\"/>");
        assertTrue(start >= 0 && start < doc.indexOf("Moved"), doc);
        assertTrue(end > doc.indexOf("Moved") && end < doc.indexOf("After"), doc);
    }

    @Test
    void anUnclosedRangeStartIsNotWritten() throws IOException {
        String doc = roundTrip("<w:p><w:customXmlInsRangeStart w:id=\"9\"/><w:r><w:t>X</w:t></w:r></w:p>");
        assertTrue(doc.indexOf("customXmlInsRangeStart") < 0, doc);
    }

    @Test
    void anEmptyHyperlinkStaysWithoutItsRelationship() throws IOException {
        String doc = roundTrip("<w:p><w:hyperlink w:anchor=\"_Toc1\" w:history=\"1\"/>"
                + "<w:r><w:t>Text</w:t></w:r></w:p>");
        int at = doc.indexOf("<w:hyperlink w:history=\"1\" w:anchor=\"_Toc1\"/>");
        assertTrue(at >= 0 && at < doc.indexOf("Text"), doc);
    }

    @Test
    void anEmbeddingWrapsTheRunsItCovered() throws IOException {
        String doc = roundTrip("<w:p><w:r><w:t xml:space=\"preserve\">Before </w:t></w:r>"
                + "<w:dir w:val=\"rtl\"><w:r><w:t>One</w:t></w:r><w:r><w:rPr><w:b/></w:rPr>"
                + "<w:t>Two</w:t></w:r></w:dir><w:bdo w:val=\"ltr\"><w:r><w:t>Three</w:t></w:r></w:bdo>"
                + "</w:p>");
        int open = doc.indexOf("<w:dir w:val=\"rtl\">");
        int close = doc.indexOf("</w:dir>");
        assertTrue(open > doc.indexOf("Before") && open < doc.indexOf("One"), doc);
        assertTrue(close > doc.indexOf("Two") && close < doc.indexOf("Three"), doc);
        assertTrue(doc.indexOf("<w:bdo w:val=\"ltr\">") < doc.indexOf("Three")
                && doc.indexOf("</w:bdo>") > doc.indexOf("Three"), doc);
        assertTrue(doc.indexOf("<w:dir", open + 1) < 0, doc);
    }
}
