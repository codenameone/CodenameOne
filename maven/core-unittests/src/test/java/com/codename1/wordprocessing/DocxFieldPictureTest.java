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
import java.util.Base64;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A field whose result is a picture (Word's INCLUDEPICTURE keeps an embedded copy of the
/// linked image as its result) keeps the picture when read and written back.
class DocxFieldPictureTest extends UITestBase {

    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFBQIAX8jx0gAAAABJRU5ErkJggg==";

    private static final String DRAWING = "<w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">"
            + "<wp:extent cx=\"952500\" cy=\"952500\"/><wp:docPr id=\"1\" name=\"Picture 1\"/>"
            + "<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">"
            + "<pic:pic><pic:nvPicPr><pic:cNvPr id=\"1\" name=\"Picture 1\"/><pic:cNvPicPr/></pic:nvPicPr>"
            + "<pic:blipFill><a:blip r:embed=\"rId5\" r:link=\"rId6\"/><a:stretch><a:fillRect/></a:stretch>"
            + "</pic:blipFill><pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"952500\" cy=\"952500\"/>"
            + "</a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>"
            + "</a:graphicData></a:graphic></wp:inline></w:drawing>";

    private static byte[] docx(String body) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(out);
        String[][] parts = {
            {"[Content_Types].xml", "<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/"
                + "package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/"
                + "vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType="
                + "\"application/xml\"/><Default Extension=\"png\" ContentType=\"image/png\"/>"
                + "<Override PartName=\"/word/document.xml\" ContentType=\"application/"
                + "vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>"},
            {"_rels/.rels", "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/"
                + "package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas."
                + "openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target="
                + "\"word/document.xml\"/></Relationships>"},
            {"word/_rels/document.xml.rels", "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas."
                + "openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId5\" Type=\"http://"
                + "schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/"
                + "image1.png\"/><Relationship Id=\"rId6\" Type=\"http://schemas.openxmlformats.org/"
                + "officeDocument/2006/relationships/image\" Target=\"file:///C:/pic.TIF\" TargetMode="
                + "\"External\"/></Relationships>"},
            {"word/document.xml", "<?xml version=\"1.0\"?><w:document xmlns:w=\"" + W + "\" xmlns:r=\"http://"
                + "schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:wp=\"http://schemas."
                + "openxmlformats.org/drawingml/2006/wordprocessingDrawing\" xmlns:a=\"http://schemas."
                + "openxmlformats.org/drawingml/2006/main\" xmlns:pic=\"http://schemas.openxmlformats.org/"
                + "drawingml/2006/picture\"><w:body>" + body + "</w:body></w:document>"}};
        for (String[] p : parts) {
            z.putNextEntry(new ZipEntry(p[0]));
            z.write(p[1].getBytes("UTF-8"));
            z.closeEntry();
        }
        z.putNextEntry(new ZipEntry("word/media/image1.png"));
        z.write(Base64.getDecoder().decode(PNG));
        z.closeEntry();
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
    void includePictureResultKeepsItsPicture() throws IOException {
        String body = "<w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText>"
                + "INCLUDEPICTURE \"pic.TIF\" \\* MERGEFORMAT</w:instrText></w:r><w:r><w:fldChar"
                + " w:fldCharType=\"separate\"/></w:r><w:r>" + DRAWING + "</w:r><w:r><w:fldChar"
                + " w:fldCharType=\"end\"/></w:r></w:p>";
        Document d = Document.read(new ByteArrayInputStream(docx(body)), Document.Format.DOCX);
        String xml = written(d);
        assertEquals(1, count(xml, "<w:drawing"), xml);
        assertTrue(xml.indexOf("INCLUDEPICTURE") >= 0, xml);
        int sep = xml.indexOf("fldCharType=\"separate\"");
        int pic = xml.indexOf("<w:drawing");
        int end = xml.indexOf("fldCharType=\"end\"");
        assertTrue(sep >= 0 && sep < pic && pic < end, xml);
    }
}
