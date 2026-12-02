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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// OpenDocument variables and document dates read as live fields carrying their real
/// attributes, and a paragraph's shading is written as the area fill LibreOffice reads.
class OdtVariableFieldsTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:number=\"urn:oasis:names:tc:opendocument:xmlns:datastyle:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\"";

    private static byte[] source() throws IOException {
        String content = "<office:document-content" + NS + "><office:automatic-styles>"
                + "<style:style style:name=\"P1\" style:family=\"paragraph\">"
                + "<style:paragraph-properties fo:background-color=\"#ffcc00\"/></style:style>"
                + "<number:date-style style:name=\"N37\"><number:day number:style=\"long\"/>"
                + "<number:text>.</number:text><number:month/></number:date-style>"
                + "</office:automatic-styles><office:body><office:text>"
                + "<text:p text:style-name=\"P1\">A<text:variable-set text:name=\"total\""
                + " office:value-type=\"float\" office:value=\"42\">42</text:variable-set>"
                + " <text:variable-input text:name=\"who\" text:description=\"Your name\""
                + " office:value-type=\"string\" text:display=\"value\">Ann</text:variable-input>"
                + " <text:variable-get text:name=\"total\">42</text:variable-get>"
                + " <text:modification-date style:data-style-name=\"N37\">02.12</text:modification-date>"
                + "</text:p></office:text></office:body></office:document-content>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "content.xml", content.getBytes("UTF-8"));
        zip.finish();
        return out.toByteArray();
    }

    private static void put(com.codename1.io.zip.ZipArchiveOutputStream zip, String name, byte[] b)
            throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(b, 0, b.length);
        zip.closeEntry();
    }

    @Test
    void variablesAndDatesStayLiveFields() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(source()), Document.Format.ODT);
        String c = content(d);
        assertTrue(c.indexOf("<text:variable-set text:name=\"total\" office:value-type=\"float\""
                + " office:value=\"42\"") >= 0, c);
        assertTrue(c.indexOf("<text:variable-input text:name=\"who\" text:description=\"Your name\""
                + " office:value-type=\"string\" text:display=\"value\"") >= 0, c);
        assertTrue(c.indexOf("<text:variable-get text:name=\"total\"") >= 0, c);
        assertTrue(c.indexOf("<text:modification-date style:data-style-name=\"N37\"") >= 0, c);
        assertTrue(c.indexOf("<number:month/>") >= 0, c);
        assertTrue(c.indexOf("<loext:graphic-properties draw:fill=\"solid\" draw:fill-color=\"#ffcc00\"/>")
                >= 0, c);
        // the reread document writes the same fields again
        Document again = Document.read(new ByteArrayInputStream(write(d)), Document.Format.ODT);
        assertEquals(c, content(again));
    }

    @Test
    void anEditedVariableFallsBackToItsInstruction() throws IOException {
        Field f = new Field("SET total", "42", false).withOdfAttributes(" text:name=\"total\"");
        assertEquals(" text:name=\"total\"", f.withResult("7").odfAttributes);
        assertNull(f.withInstruction("SET sum").odfAttributes);
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p", RichText.of(f.withInstruction("SET sum"), TextStyle.DEFAULT)));
        String c = content(new Document(b, PageSpec.A4, "Vars", 100));
        assertTrue(c.indexOf("<text:variable-set text:name=\"sum\" office:value-type=\"string\"") >= 0, c);
    }

    private static byte[] write(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        return out.toByteArray();
    }

    private static String content(Document d) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(write(d)));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("content.xml".equals(e.getName())) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    o.write(buf, 0, n);
                }
                return new String(o.toByteArray(), "UTF-8");
            }
        }
        throw new IOException("no content.xml");
    }
}
