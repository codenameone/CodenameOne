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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Page-anchored shapes, 3D scenes, nested sections and links of spaces survive an unedited
/// OpenDocument round trip.
class OdtKeptShapesAndNestedSectionsTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:dr3d=\"urn:oasis:names:tc:opendocument:xmlns:dr3d:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\"";

    private static byte[] source() throws IOException {
        String content = "<office:document-content" + NS + "><office:automatic-styles>"
                + "<style:style style:name=\"gr1\" style:family=\"graphic\"><style:graphic-properties"
                + " draw:stroke=\"solid\"/></style:style>"
                + "<style:style style:name=\"gr2\" style:family=\"graphic\"><style:graphic-properties"
                + " draw:fill-color=\"#ff0000\"/></style:style>"
                + "<style:style style:name=\"Sect1\" style:family=\"section\"><style:section-properties"
                + " fo:background-color=\"#ffbf00\"/></style:style>"
                + "<style:style style:name=\"Sect2\" style:family=\"section\"><style:section-properties"
                + " fo:background-color=\"#158466\"/></style:style>"
                + "</office:automatic-styles><office:body><office:text>"
                + "<draw:g text:anchor-type=\"page\" draw:name=\"Group\" draw:style-name=\"gr1\">"
                + "<draw:rect draw:style-name=\"gr1\" svg:width=\"1cm\" svg:height=\"1cm\"/></draw:g>"
                + "<text:p>Scene<dr3d:scene text:anchor-type=\"paragraph\" draw:style-name=\"gr2\""
                + " svg:width=\"2cm\" svg:height=\"1cm\"><dr3d:light dr3d:enabled=\"true\"/>"
                + "<dr3d:sphere/></dr3d:scene></text:p>"
                + "<text:section text:style-name=\"Sect1\" text:name=\"Outer\"><text:p>outer</text:p>"
                + "<text:section text:style-name=\"Sect2\" text:name=\"Inner\"><text:p>inner</text:p>"
                + "</text:section><text:p>after</text:p></text:section>"
                + "<text:p>x<text:a xlink:href=\"http://example.com\" xlink:type=\"simple\">"
                + "<text:s/><text:s/></text:a></text:p>"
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
        return "";
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    void shapesScenesNestedSectionsAndSpaceLinksGoBackAsRead() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(source()), Document.Format.ODT);
        String c = content(d);
        assertTrue(c.contains("<draw:g text:anchor-type=\"page\" draw:name=\"Group\""
                + " draw:style-name=\"cn1o-gr1\">"), c);
        assertTrue(c.contains("style:name=\"cn1o-gr1\""), c);
        assertTrue(c.contains("<dr3d:scene text:anchor-type=\"paragraph\" draw:style-name=\"cn1o-gr2\""), c);
        assertTrue(c.contains("<dr3d:light dr3d:enabled=\"true\"/><dr3d:sphere/>"), c);
        assertTrue(c.contains("fo:background-color=\"#158466\""), c);
        int outer = c.indexOf("text:name=\"Outer\"");
        int inner = c.indexOf("text:name=\"Inner\"");
        int after = c.indexOf(">after<");
        assertTrue(outer > 0 && inner > outer && after > inner, c);
        assertEquals(2, count(c, "</text:section>"), c);
        assertTrue(c.indexOf("</text:section>") < after, c);
        assertTrue(c.lastIndexOf("</text:section>") > after, c);
        assertTrue(c.contains("http://example.com"), c);
    }

    @Test
    void anEditedParagraphInANestedSectionIsWrittenFromTheModel() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(source()), Document.Format.ODT);
        List<Block> blocks = new ArrayList<Block>();
        for (int i = 0; i < d.size(); i++) {
            Block b = d.get(i);
            if (b instanceof Paragraph && "inner".equals(((Paragraph) b).text.plainText())) {
                b = new Paragraph("edited", RichText.of("changed", TextStyle.DEFAULT));
            }
            blocks.add(b);
        }
        String c = content(d.withBlocks(blocks));
        assertTrue(c.contains(">changed<"), c);
        assertFalse(c.contains(">inner<"), c);
        assertTrue(c.indexOf("text:name=\"Inner\"") < c.indexOf(">changed<"), c);
        assertEquals(2, count(c, "</text:section>"), c);
    }
}
