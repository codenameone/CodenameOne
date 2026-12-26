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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Widow control: the model defaults it on, Word and ODF default it off when nothing in the
/// style chain names it, so a save has to say it wherever the two would differ.
class DocxWidowControlTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
    private static final String WML = "application/vnd.openxmlformats-officedocument.wordprocessingml.";

    static byte[] source(String bodyXml, String docDefaults) throws IOException {
        String ct = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/word/document.xml\" ContentType=\"" + WML + "document.main+xml\"/>"
                + "<Override PartName=\"/word/styles.xml\" ContentType=\"" + WML + "styles+xml\"/></Types>";
        String root = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"" + REL + "officeDocument\" Target=\"word/document.xml\"/>"
                + "</Relationships>";
        String rels = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId3\" Type=\"" + REL + "styles\" Target=\"styles.xml\"/></Relationships>";
        String body = "<w:document" + NS + "><w:body>" + bodyXml + "</w:body></w:document>";
        String styles = "<w:styles" + NS + ">" + docDefaults + "</w:styles>";
        return DocxFormatTest.zip(new String[] {"[Content_Types].xml", "_rels/.rels", "word/document.xml",
            "word/_rels/document.xml.rels", "word/styles.xml"}, new String[] {ct, root, body, rels, styles});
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

    static byte[] save(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, f);
        return o.toByteArray();
    }

    private static boolean widow(Document d, int i) {
        return ((Paragraph) d.blocks.get(i)).widowControl;
    }

    @Test
    void writerDefaultsTurnItOnAndAnOffParagraphSaysSo() throws IOException {
        Document d = DocxFormatTest.read(source("<w:p><w:r><w:t>On</w:t></w:r></w:p>"
                + "<w:p><w:pPr><w:widowControl w:val=\"0\"/></w:pPr><w:r><w:t>Off</w:t></w:r></w:p>", ""));
        assertTrue(widow(d, 0));
        assertFalse(widow(d, 1));
        byte[] out = save(d, Document.Format.DOCX);
        String styles = part(out, "word/styles.xml");
        assertTrue(styles.indexOf("<w:pPrDefault><w:pPr><w:widowControl/>") >= 0, styles);
        assertTrue(part(out, "word/document.xml").indexOf("<w:widowControl w:val=\"0\"/>") >= 0);
        Document again = DocxFormatTest.read(out);
        assertTrue(widow(again, 0));
        assertFalse(widow(again, 1));
        String odt = part(save(d, Document.Format.ODT), "styles.xml");
        assertTrue(odt.indexOf("fo:widows=\"2\" fo:orphans=\"2\"") >= 0, "the ODF default style turns it on");
    }

    @Test
    void carriedDefaultsWithoutItLeaveItOffAndAnOnParagraphSaysSo() throws IOException {
        String defaults = "<w:docDefaults><w:rPrDefault><w:rPr><w:sz w:val=\"22\"/></w:rPr></w:rPrDefault>"
                + "<w:pPrDefault/></w:docDefaults>";
        Document d = DocxFormatTest.read(source("<w:p><w:r><w:t>Off</w:t></w:r></w:p>"
                + "<w:p><w:pPr><w:widowControl/></w:pPr><w:r><w:t>On</w:t></w:r></w:p>", defaults));
        assertFalse(widow(d, 0), "nothing in the style chain names it: off, as Word reads it");
        assertTrue(widow(d, 1));
        byte[] out = save(d, Document.Format.DOCX);
        assertTrue(part(out, "word/document.xml").indexOf("<w:widowControl/>") >= 0);
        Document again = DocxFormatTest.read(out);
        assertFalse(widow(again, 0));
        assertTrue(widow(again, 1));
    }

    @Test
    void aParagraphOverridingItsStyleSaysSoEitherWay() throws IOException {
        String styles = "<w:docDefaults><w:pPrDefault><w:pPr><w:widowControl/></w:pPr></w:pPrDefault></w:docDefaults>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Tight\"><w:name w:val=\"Tight\"/>"
                + "<w:pPr><w:keepNext/><w:keepLines/><w:pageBreakBefore/><w:widowControl w:val=\"0\"/></w:pPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Loose\"><w:name w:val=\"Loose\"/>"
                + "<w:basedOn w:val=\"Tight\"/></w:style>";
        Document d = DocxFormatTest.read(source("<w:p><w:pPr><w:pStyle w:val=\"Tight\"/></w:pPr><w:r><w:t>Style</w:t></w:r></w:p>"
                + "<w:p><w:pPr><w:pStyle w:val=\"Loose\"/><w:keepNext w:val=\"0\"/><w:keepLines w:val=\"0\"/>"
                + "<w:pageBreakBefore w:val=\"0\"/><w:widowControl/></w:pPr><w:r><w:t>Own</w:t></w:r></w:p>", styles));
        Paragraph s = (Paragraph) d.blocks.get(0);
        Paragraph o = (Paragraph) d.blocks.get(1);
        assertTrue(s.keepNext && s.keepLines && s.pageBreak && !s.widowControl);
        assertTrue(!o.keepNext && !o.keepLines && !o.pageBreak && o.widowControl);
        Document again = DocxFormatTest.read(save(d, Document.Format.DOCX));
        s = (Paragraph) again.blocks.get(0);
        o = (Paragraph) again.blocks.get(1);
        assertTrue(s.keepNext && s.keepLines && s.pageBreak && !s.widowControl, "the style's values stay");
        assertFalse(o.keepNext, "off under an on style");
        assertFalse(o.keepLines);
        assertFalse(o.pageBreak);
        assertTrue(o.widowControl, "on under an off style");
    }
}
