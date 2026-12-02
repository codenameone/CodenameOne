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
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Content a save used to rewrite or drop that is now written back as it was read: equation
/// markup with its run fonts, a chart drawing, unedited header paragraphs.
class DocxKeptMarkupTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
            + " xmlns:m=\"http://schemas.openxmlformats.org/officeDocument/2006/math\""
            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
            + " xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\"";
    private static final String MATH = "<m:oMath><m:r><w:rPr><w:rFonts w:ascii=\"Cambria Math\"/></w:rPr>"
            + "<m:t>x=1</m:t></m:r></m:oMath>";
    private static final String CHART = "<w:drawing><wp:inline><wp:extent cx=\"5486400\" cy=\"3200400\"/>"
            + "<wp:docPr id=\"1\" name=\"Chart 1\"/><a:graphic "
            + "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">"
            + "<a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/chart\">"
            + "<c:chart xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\" r:id=\"rId9\"/>"
            + "</a:graphicData></a:graphic></wp:inline></w:drawing>";
    private static final String HEADER_P = "<w:p><w:pPr><w:pStyle w:val=\"Header\"/></w:pPr><w:r><w:rPr>"
            + "<w:lang w:val=\"de-DE\"/></w:rPr><w:t>Kopf</w:t></w:r></w:p>";

    private static Document source() throws IOException {
        String body = "<w:document" + NS + "><w:body><w:p>" + MATH + "</w:p><w:p><w:r><w:rPr><w:noProof/>"
                + "</w:rPr>" + CHART + "</w:r></w:p><w:sectPr><w:headerReference w:type=\"default\" "
                + "r:id=\"rId2\"/></w:sectPr></w:body></w:document>";
        String rels = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/"
                + "relationships/header\" Target=\"header1.xml\"/></Relationships>";
        String header = "<w:hdr" + NS + ">" + HEADER_P + "</w:hdr>";
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml",
                "word/_rels/document.xml.rels", "word/header1.xml"}, new String[] {body, rels, header}));
    }

    private static String part(Document d, String suffix) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(o.toByteArray()));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (e.getName().startsWith("word/") && e.getName().endsWith(suffix)) {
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

    @Test
    void writesEquationMarkupWithItsRunFonts() throws IOException {
        String doc = part(source(), "document.xml");
        assertTrue(doc.indexOf("<w:rFonts w:ascii=\"Cambria Math\"/></w:rPr><m:t>x=1</m:t>") >= 0, doc);
    }

    @Test
    void keepsADrawingTheModelCannotShow() throws IOException {
        String doc = part(source(), "document.xml");
        assertTrue(doc.indexOf("drawingml/2006/chart\"") >= 0, doc);
        assertTrue(doc.indexOf("r:id=\"rIdCn1K") >= 0, doc);
    }

    @Test
    void repeatsAnUneditedHeaderUntilItChanges() throws IOException {
        Document d = source();
        String header = part(d, "header1.xml");
        assertNotNull(header);
        assertTrue(header.indexOf(HEADER_P) >= 0, header);
        List<Block> other = new ArrayList<Block>();
        other.add(new Paragraph("p-new", RichText.of("Neu")));
        String edited = part(d.withHeaders(other, d.footer, d.firstHeader, d.firstFooter),
                "header1.xml");
        assertFalse(edited.indexOf("de-DE") >= 0, edited);
        assertTrue(edited.indexOf("Neu") >= 0, edited);
    }
}
