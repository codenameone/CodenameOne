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

/// A symbol glyph, a stated outline level, the mail merge settings and a page background fill:
/// what the file says that a save writes back.
class DocxSymbolAndPageCarryTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";
    private static final String VNS = " xmlns:v=\"urn:schemas-microsoft-com:vml\""
            + " xmlns:o=\"urn:schemas-microsoft-com:office:office\"";
    private static final String RELS = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
    private static final String TYPES = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package."
            + "relationships+xml\"/><Default Extension=\"png\" ContentType=\"image/png\"/>"
            + "<Override PartName=\"/word/document.xml\" ContentType=\""
            + "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
            + "<Override PartName=\"/word/settings.xml\" ContentType=\"application/vnd."
            + "openxmlformats-officedocument.wordprocessingml.settings+xml\"/></Types>";
    private static final String ROOT = RELS + "<Relationship Id=\"rId1\" Type=\"" + REL + "officeDocument\" "
            + "Target=\"word/document.xml\"/></Relationships>";
    private static final String SETTINGS = "<w:settings" + NS + "><w:zoom w:percent=\"100\"/>"
            + "<w:defaultTabStop w:val=\"720\"/></w:settings>";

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

    private static byte[] pack(String body, String docRels, String settings, boolean picture) throws IOException {
        String rels = RELS + "<Relationship Id=\"rId1\" Type=\"" + REL + "settings\" Target=\"settings.xml\"/>"
                + docRels + "</Relationships>";
        if (picture) {
            return DocxFormatTest.zip(new String[] {"[Content_Types].xml", "_rels/.rels", "word/document.xml",
                    "word/_rels/document.xml.rels", "word/settings.xml", "word/media/bg.png"},
                    new String[] {TYPES, ROOT, body, rels, settings, "PNG"});
        }
        return DocxFormatTest.zip(new String[] {"[Content_Types].xml", "_rels/.rels", "word/document.xml",
                "word/_rels/document.xml.rels", "word/settings.xml"},
                new String[] {TYPES, ROOT, body, rels, settings});
    }

    @Test
    void symbolKeepsItsFontAndIsWrittenBackAsSym() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:r><w:t>a</w:t><w:sym w:font=\"Wingdings\" "
                + "w:char=\"F0E7\"/><w:t>b</w:t></w:r></w:p></w:body></w:document>";
        String s = part(save(DocxFormatTest.read(pack(body, "", SETTINGS, false))), "word/document.xml");
        assertTrue(s.indexOf("<w:sym w:font=\"Wingdings\" w:char=\"F0E7\"/>") >= 0, s);
        assertTrue(s.indexOf("Wingdings\"") < s.indexOf("<w:sym"), s);
        assertTrue(s.indexOf(">a<") >= 0 && s.indexOf(">b<") >= 0, s);
    }

    @Test
    void statedOutlineLevelOnAHeadingIsKept() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:pPr><w:pStyle w:val=\"Heading3\"/>"
                + "<w:outlineLvl w:val=\"2\"/></w:pPr><w:r><w:t>h</w:t></w:r></w:p>"
                + "<w:p><w:pPr><w:outlineLvl w:val=\"9\"/></w:pPr><w:r><w:t>t</w:t></w:r></w:p>"
                + "</w:body></w:document>";
        String s = part(save(DocxFormatTest.read(pack(body, "", SETTINGS, false))), "word/document.xml");
        assertTrue(s.indexOf("<w:outlineLvl w:val=\"2\"/>") >= 0, s);
        assertTrue(s.indexOf("<w:outlineLvl w:val=\"9\"/>") >= 0, s);
    }

    @Test
    void mailMergeSettingsAreCarried() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:r><w:t>x</w:t></w:r></w:p></w:body></w:document>";
        String settings = "<w:settings" + NS + "><w:zoom w:percent=\"100\"/><w:mailMerge><w:mainDocumentType "
                + "w:val=\"formLetters\"/><w:dataType w:val=\"textFile\"/><w:query w:val=\"SELECT * FROM t\"/>"
                + "</w:mailMerge><w:defaultTabStop w:val=\"720\"/></w:settings>";
        byte[] src = pack(body, "", settings, false);
        String s = part(PackagePassthrough.carry(src, save(DocxFormatTest.read(src))), "word/settings.xml");
        int at = s.indexOf("<w:mailMerge>");
        assertTrue(at >= 0, s);
        assertTrue(s.indexOf("<w:query w:val=\"SELECT * FROM t\"/>") > at, s);
        int tab = s.indexOf("<w:defaultTabStop");
        assertTrue(tab < 0 || tab > at, s);
    }

    @Test
    void mailMergeNamingARelationshipIsLeftOut() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p><w:r><w:t>x</w:t></w:r></w:p></w:body></w:document>";
        String settings = "<w:settings" + NS + "><w:mailMerge><w:mainDocumentType w:val=\"formLetters\"/>"
                + "<w:dataSource r:id=\"rId9\"/></w:mailMerge></w:settings>";
        byte[] src = pack(body, "", settings, false);
        String s = part(PackagePassthrough.carry(src, save(DocxFormatTest.read(src))), "word/settings.xml");
        assertTrue(s == null || s.indexOf("<w:mailMerge") < 0, s);
    }

    @Test
    void pageBackgroundFillIsCarriedWithItsPicture() throws IOException {
        String body = "<w:document" + NS + VNS + "><w:background w:color=\"FFFFCC\"><v:background "
                + "id=\"_x0000_s1025\" o:bwmode=\"white\" fillcolor=\"#ffc\"><v:fill r:id=\"rId2\" type=\"tile\"/>"
                + "</v:background></w:background><w:body><w:p><w:r><w:t>x</w:t></w:r></w:p><w:sectPr/></w:body></w:document>";
        String rel = "<Relationship Id=\"rId2\" Type=\"" + REL + "image\" Target=\"media/bg.png\"/>";
        byte[] src = pack(body, rel, SETTINGS, true);
        byte[] out = PackagePassthrough.carry(src, save(DocxFormatTest.read(src)));
        String s = part(out, "word/document.xml");
        int at = s.indexOf("<w:background w:color=\"");
        assertTrue(at >= 0 && s.indexOf("<v:fill r:id=\"", at) > at, s);
        assertTrue(s.indexOf("xmlns:v=\"urn:schemas-microsoft-com:vml\"") >= 0, s);
        int idAt = s.indexOf("r:id=\"", s.indexOf("<v:fill")) + 6;
        String id = s.substring(idAt, s.indexOf('"', idAt));
        String r = part(out, "word/_rels/document.xml.rels");
        int relAt = r.indexOf("Id=\"" + id + "\"");
        assertTrue(relAt >= 0, r);
        int tAt = r.indexOf("Target=\"/", relAt) + 9;
        String target = r.substring(tAt, r.indexOf('"', tAt));
        assertEquals("PNG", part(out, target));
    }

    /// A drawing in the body that declares the VML namespace on its own element must not stand
    /// in for a declaration on the root: the carried background sits outside that drawing, and
    /// its `v:` prefix was left unbound (a malformed part) when any declaration in the part
    /// counted.
    @Test
    void backgroundDeclaresVmlOnTheRootWhenOnlyADrawingDoes() throws IOException {
        String body = "<w:document" + NS + "><w:background w:color=\"FFFFCC\"><v:background" + VNS
                + " id=\"_x0000_s1025\" o:bwmode=\"white\" fillcolor=\"#ffc\"><v:fill r:id=\"rId2\" type=\"tile\"/>"
                + "</v:background></w:background><w:body><w:p><w:r><w:pict><v:rect" + VNS
                + " style=\"width:10pt;height:10pt\"/></w:pict></w:r></w:p><w:sectPr/></w:body></w:document>";
        String rel = "<Relationship Id=\"rId2\" Type=\"" + REL + "image\" Target=\"media/bg.png\"/>";
        byte[] src = pack(body, rel, SETTINGS, true);
        byte[] out = PackagePassthrough.carry(src, save(DocxFormatTest.read(src)));
        String s = part(out, "word/document.xml");
        assertTrue(s.indexOf("<v:fill") >= 0, s);
        int rootAt = s.indexOf("<w:document");
        String root = s.substring(rootAt, s.indexOf('>', rootAt));
        assertTrue(root.indexOf("xmlns:v=\"urn:schemas-microsoft-com:vml\"") >= 0, root);
    }

    @Test
    void changedBackgroundColorDropsTheFill() throws IOException {
        String body = "<w:document" + NS + VNS + "><w:background w:color=\"FFFFCC\"><v:background "
                + "id=\"_x0000_s1025\"><v:fill type=\"tile\" color2=\"black\"/></v:background></w:background>"
                + "<w:body><w:p><w:r><w:t>x</w:t></w:r></w:p><w:sectPr/></w:body></w:document>";
        byte[] src = pack(body, "", SETTINGS, false);
        Document d = DocxFormatTest.read(src);
        d = d.withPage(d.page.withPageColor(0x112233));
        String s = part(PackagePassthrough.carry(src, save(d)), "word/document.xml");
        assertTrue(s.indexOf("<v:background") < 0, s);
    }
}
