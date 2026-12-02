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

import com.codename1.impl.office.PackagePassthrough;
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Word markup the model does not hold that a save writes back: a field whose result runs
/// over several paragraphs, a content control around a table cell, the attached template.
class DocxFieldWrapperCarryTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";
    private static final String RELS = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";

    private static Document read(String body) throws IOException {
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"},
                new String[] {"<w:document" + NS + "><w:body>" + body + "</w:body></w:document>"}));
    }

    private static byte[] save(Document d) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        return o.toByteArray();
    }

    private static String part(byte[] zip, String name) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (e.getName().equals(name)) {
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

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    void keepsAFieldWhoseResultSpansParagraphs() throws IOException {
        String doc = part(save(read("<w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r>"
                + "<w:instrText> TOC \\o \"1-3\" </w:instrText></w:r><w:r><w:fldChar "
                + "w:fldCharType=\"separate\"/></w:r><w:r><w:t>One</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>Two</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>Three</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>")),
                "word/document.xml");
        assertEquals(1, count(doc, "w:fldCharType=\"begin\""), doc);
        assertEquals(1, count(doc, "w:fldCharType=\"separate\""), doc);
        assertEquals(1, count(doc, "w:fldCharType=\"end\""), doc);
        assertTrue(doc.indexOf("TOC \\o &quot;1-3&quot;") >= 0, doc);
        int sep = doc.indexOf("separate");
        assertTrue(sep < doc.indexOf(">One<") && doc.indexOf(">Three<") < doc.indexOf("\"end\""), doc);
    }

    @Test
    void keepsAContentControlAroundACell() throws IOException {
        String sdtPr = "<w:sdtPr><w:alias w:val=\"Cell\"/><w:id w:val=\"7\"/></w:sdtPr>";
        String doc = part(save(read("<w:tbl><w:tr><w:sdt>" + sdtPr + "<w:sdtContent><w:tc><w:p><w:r>"
                + "<w:t>A</w:t></w:r></w:p></w:tc></w:sdtContent></w:sdt><w:tc><w:p><w:r><w:t>B</w:t>"
                + "</w:r></w:p></w:tc></w:tr></w:tbl><w:p/>")), "word/document.xml");
        assertTrue(doc.indexOf("<w:sdt>" + sdtPr + "<w:sdtContent><w:tc>") >= 0, doc);
        assertEquals(1, count(doc, "<w:sdt>"), doc);
        assertTrue(doc.indexOf("</w:tc></w:sdtContent></w:sdt><w:tc>") >= 0, doc);
    }

    @Test
    void readsAControlAroundSeveralCellsAsPlainCells() throws IOException {
        String doc = part(save(read("<w:tbl><w:tr><w:sdt><w:sdtPr><w:id w:val=\"7\"/></w:sdtPr>"
                + "<w:sdtContent><w:tc><w:p/></w:tc><w:tc><w:p/></w:tc></w:sdtContent></w:sdt></w:tr>"
                + "</w:tbl><w:p/>")), "word/document.xml");
        assertEquals(0, count(doc, "<w:sdt>"), doc);
        assertEquals(2, count(doc, "<w:tc>"), doc);
    }

    @Test
    void keepsTheAttachedTemplateWithItsRelationship() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:r><w:t>x</w:t></w:r></w:p></w:body></w:document>";
        String rels = RELS + "<Relationship Id=\"rId1\" Type=\"" + REL + "settings\" Target=\"settings.xml\"/>"
                + "</Relationships>";
        String settings = "<w:settings" + NS + "><w:zoom w:percent=\"100\"/><w:attachedTemplate r:id=\"rId1\"/>"
                + "<w:defaultTabStop w:val=\"720\"/></w:settings>";
        String setRels = RELS + "<Relationship Id=\"rId1\" Type=\"" + REL + "attachedTemplate\" "
                + "Target=\"file:///C:/Templates/Report.dotm\" TargetMode=\"External\"/></Relationships>";
        String root = RELS + "<Relationship Id=\"rId1\" Type=\"" + REL + "officeDocument\" "
                + "Target=\"word/document.xml\"/></Relationships>";
        String types = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package."
                + "relationships+xml\"/><Override PartName=\"/word/document.xml\" ContentType=\""
                + "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                + "<Override PartName=\"/word/settings.xml\" ContentType=\"application/vnd."
                + "openxmlformats-officedocument.wordprocessingml.settings+xml\"/></Types>";
        byte[] src = DocxFormatTest.zip(new String[] {"[Content_Types].xml", "_rels/.rels", "word/document.xml",
                "word/_rels/document.xml.rels", "word/settings.xml", "word/_rels/settings.xml.rels"},
                new String[] {types, root, body, rels, settings, setRels});
        byte[] out = PackagePassthrough.carry(src, save(DocxFormatTest.read(src)));
        String s = part(out, "word/settings.xml");
        String r = part(out, "word/_rels/settings.xml.rels");
        int at = s.indexOf("<w:attachedTemplate");
        assertTrue(at >= 0 && at < s.indexOf("<w:defaultTabStop"), s);
        int idAt = s.indexOf("r:id=\"", at) + 6;
        String id = s.substring(idAt, s.indexOf('"', idAt));
        assertTrue(r != null && r.indexOf("Id=\"" + id + "\"") >= 0, r);
        assertTrue(r.indexOf("Target=\"file:///C:/Templates/Report.dotm\" TargetMode=\"External\"") >= 0, r);
    }
}
