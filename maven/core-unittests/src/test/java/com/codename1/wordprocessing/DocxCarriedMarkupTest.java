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
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Word markup the model reads only part of -- a tracked change inside a field's code, a
/// ruby's own properties -- written back as read while the content is unedited.
class DocxCarriedMarkupTest extends UITestBase {

    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private static byte[] docx(String body) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(out);
        String[][] parts = {
            {"[Content_Types].xml", "<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/"
                + "package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/"
                + "vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType="
                + "\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/"
                + "vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>"},
            {"_rels/.rels", "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/"
                + "package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas."
                + "openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target="
                + "\"word/document.xml\"/></Relationships>"},
            {"word/document.xml", "<?xml version=\"1.0\"?><w:document xmlns:w=\"" + W + "\"><w:body>" + body
                + "</w:body></w:document>"}};
        for (String[] p : parts) {
            z.putNextEntry(new ZipEntry(p[0]));
            z.write(p[1].getBytes("UTF-8"));
            z.closeEntry();
        }
        z.close();
        return out.toByteArray();
    }

    private static String written(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.DOCX);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()));
        ZipEntry e;
        while ((e = z.getNextEntry()) != null) {
            if ("word/document.xml".equals(e.getName())) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = z.read(buf)) > 0) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        throw new AssertionError("no document part");
    }


    @Test
    void trackedChangeInsideHyperlinkCodeIsKept() throws IOException {
        String del = "<w:del w:id=\"1\" w:author=\"A\" w:date=\"2023-03-13T16:18:00Z\"><w:r>"
                + "<w:delInstrText>HYPERLINK \"https://old.example/\"</w:delInstrText></w:r></w:del>";
        String ins = "<w:ins w:id=\"0\" w:author=\"A\" w:date=\"2023-03-13T16:18:00Z\"><w:r>"
                + "<w:instrText>HYPERLINK \"https://new.example/\"</w:instrText></w:r></w:ins>";
        String body = "<w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r>" + ins + del
                + "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>Link</w:t></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>";
        Document d = Document.read(new ByteArrayInputStream(docx(body)), Document.Format.DOCX);
        String xml = written(d);
        assertTrue(xml.indexOf(del) > 0, xml);
        assertTrue(xml.indexOf(ins) > 0, xml);
        assertTrue(xml.indexOf(">Link<") > xml.indexOf(del), xml);
    }

    @Test
    void rubyPropertiesAndGuideFormattingAreKept() throws IOException {
        String pr = "<w:rubyPr><w:rubyAlign w:val=\"distributeSpace\"/><w:hps w:val=\"10\"/>"
                + "<w:hpsRaise w:val=\"46\"/><w:hpsBaseText w:val=\"48\"/><w:lid w:val=\"ja-JP\"/></w:rubyPr>";
        String guidePr = "<w:rPr><w:rFonts w:ascii=\"MS Mincho\" w:hAnsi=\"MS Mincho\"/><w:sz w:val=\"10\"/></w:rPr>";
        String body = "<w:p><w:r><w:rPr><w:sz w:val=\"48\"/></w:rPr><w:ruby>" + pr + "<w:rt><w:r>" + guidePr
                + "<w:t>kimon</w:t></w:r></w:rt><w:rubyBase><w:r><w:rPr><w:sz w:val=\"48\"/></w:rPr>"
                + "<w:t>base</w:t></w:r></w:rubyBase></w:ruby></w:r></w:p>";
        Document d = Document.read(new ByteArrayInputStream(docx(body)), Document.Format.DOCX);
        String xml = written(d);
        assertTrue(xml.indexOf(pr) > 0, xml);
        assertTrue(xml.indexOf(guidePr + "<w:t>kimon</w:t>") > 0, xml);
        TextStyle s = ((Paragraph) d.blocks.get(0)).text.runStyle(0);
        assertFalse(s.withRuby("other").rubyPr.length() > 0);
    }

    @Test
    void emptySmartTagAndCustomXmlAroundRunsAreKept() throws IOException {
        String pr = "<w:smartTagPr><w:attr w:name=\"urn:x:Category\" w:val=\"confidential\"/></w:smartTagPr>";
        String xpr = "<w:customXmlPr><w:attr w:name=\"l\" w:val=\"337\"/></w:customXmlPr>";
        String body = "<w:p><w:smartTag w:uri=\"urn:x\" w:element=\"RDF\">" + pr + "</w:smartTag>"
                + "<w:r><w:t>Body</w:t></w:r><w:customXml w:uri=\"urn:y\" w:element=\"rc\">" + xpr
                + "<w:r><w:t>Tagged</w:t></w:r></w:customXml></w:p>";
        Document d = Document.read(new ByteArrayInputStream(docx(body)), Document.Format.DOCX);
        String xml = written(d);
        assertTrue(xml.indexOf("<w:smartTag w:uri=\"urn:x\" w:element=\"RDF\">" + pr + "</w:smartTag>") > 0, xml);
        int open = xml.indexOf("<w:customXml w:uri=\"urn:y\" w:element=\"rc\">" + xpr);
        assertTrue(open > 0 && open < xml.indexOf(">Tagged<"), xml);
        assertTrue(xml.indexOf("</w:customXml>") > xml.indexOf(">Tagged<"), xml);
    }
}
