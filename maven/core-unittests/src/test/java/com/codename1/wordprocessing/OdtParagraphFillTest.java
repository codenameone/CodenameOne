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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A paragraph's OpenDocument area fill -- an explicit "no fill", a hatch name, a colour without
/// a fill kind -- goes back as the file wrote it while the paragraph's shading is unedited.
class OdtParagraphFillTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:loext=\"urn:org:documentfoundation:names:experimental:office:xmlns:loext:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\"";

    private static byte[] source() throws IOException {
        String content = "<office:document-content" + NS + "><office:automatic-styles>"
                + "<style:style style:name=\"P1\" style:family=\"paragraph\">"
                + "<loext:graphic-properties draw:fill=\"none\" draw:fill-hatch-name=\"hatch\"/>"
                + "</style:style>"
                + "<style:style style:name=\"P2\" style:family=\"paragraph\">"
                + "<style:paragraph-properties fo:background-color=\"#00ff00\"/>"
                + "<loext:graphic-properties draw:fill-color=\"#00ff00\"/>"
                + "</style:style>"
                + "<style:style style:name=\"P3\" style:family=\"paragraph\">"
                + "<style:paragraph-properties><style:tab-stops/><style:background-image/></style:paragraph-properties>"
                + "</style:style>"
                + "</office:automatic-styles><office:body><office:text>"
                + "<text:p text:style-name=\"P3\">no tabs</text:p>"
                + "<text:p text:style-name=\"P1\">none</text:p>"
                + "<text:p text:style-name=\"P2\">green</text:p>"
                + "</office:text></office:body></office:document-content>";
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

    private static String content(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()));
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

    @Test
    void sourceFillIsKeptWhileShadingIsUnedited() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(source()), Document.Format.ODT);
        String c = content(d);
        assertTrue(c.indexOf("<loext:graphic-properties draw:fill=\"none\" draw:fill-hatch-name=\"hatch\"/>") >= 0, c);
        assertTrue(c.indexOf("<loext:graphic-properties draw:fill-color=\"#00ff00\"/>") >= 0, c);
        assertFalse(c.indexOf("draw:fill=\"solid\"") >= 0, c);
        // a stated empty tab list clears the style's tab stops, and is kept
        assertTrue(c.indexOf("<style:tab-stops/>") >= 0, c);
        Paragraph cleared = (Paragraph) d.blocks.get(0);
        assertTrue(cleared.odfNoTabs);
        assertTrue(cleared.odfNoImage);
        assertTrue(c.indexOf("<style:tab-stops/><style:background-image/></style:paragraph-properties>") >= 0, c);
        assertFalse(cleared.withTabs(java.util.Collections.singletonList(new TabStop(36, TabStop.LEFT, (char) 0)))
                .tabs.isEmpty());
    }

    @Test
    void editedShadingFallsBackToTheModel() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(source()), Document.Format.ODT);
        Paragraph green = (Paragraph) d.blocks.get(2);
        assertNotNull(green.keptOdfFill());
        assertNull(green.withShading(0xff0000).keptOdfFill());
        String c = content(new Document(java.util.Collections.<Block>singletonList(
                green.withShading(0xff0000)), d.page, "", 10));
        assertTrue(c.indexOf("draw:fill=\"solid\" draw:fill-color=\"#ff0000\"") >= 0, c);
    }

    @Test
    void standardMasterWithoutLayoutKeepsItsHeader() throws IOException {
        String styles = "<office:document-styles" + NS + "><office:master-styles>"
                + "<style:master-page style:name=\"Standard\"><style:header><text:p>Head text</text:p>"
                + "</style:header></style:master-page>"
                + "<style:master-page style:name=\"First_20_Page\"><style:header><text:p/></style:header>"
                + "</style:master-page></office:master-styles></office:document-styles>";
        String content = "<office:document-content" + NS + "><office:body><office:text>"
                + "<text:p>body</text:p></office:text></office:body></office:document-content>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "styles.xml", styles.getBytes("UTF-8"));
        put(zip, "content.xml", content.getBytes("UTF-8"));
        zip.finish();
        Document d = Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.ODT);
        assertTrue(!d.header.isEmpty() && "Head text".equals(((Paragraph) d.header.get(0)).text.toString()),
                String.valueOf(d.header));
    }
}
