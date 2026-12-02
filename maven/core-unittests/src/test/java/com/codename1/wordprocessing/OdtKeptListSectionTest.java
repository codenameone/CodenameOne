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
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A list style with a picture bullet and a section of the body go back as they were read while
/// unedited, and an edited list falls back to the model.
class OdtKeptListSectionTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\"";

    private static final byte[] GIF = {'G', 'I', 'F', '8', '9', 'a', 1, 0, 1, 0, 0, 0, 0, ';'};

    private static byte[] source() throws IOException {
        String content = "<office:document-content" + NS + "><office:automatic-styles>"
                + "<text:list-style style:name=\"L1\"><text:list-level-style-image text:level=\"1\""
                + " xlink:href=\"Pictures/dot.gif\" xlink:type=\"simple\"><style:list-level-properties"
                + " fo:width=\"3mm\" fo:height=\"3mm\"/></text:list-level-style-image></text:list-style>"
                + "<style:style style:name=\"Sect1\" style:family=\"section\"><style:section-properties"
                + " fo:background-color=\"#ffcc00\" fo:margin-left=\"1cm\"/></style:style>"
                + "</office:automatic-styles><office:body><office:text>"
                + "<text:list text:style-name=\"L1\"><text:list-item><text:p>pictured</text:p>"
                + "</text:list-item></text:list>"
                + "<text:section text:style-name=\"Sect1\" text:name=\"Boxed\"><text:p>inside</text:p>"
                + "</text:section><text:p>after</text:p>"
                + "</office:text></office:body></office:document-content>";
        String manifest = "<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:"
                + "manifest:1.0\"><manifest:file-entry manifest:full-path=\"Pictures/dot.gif\""
                + " manifest:media-type=\"image/gif\"/></manifest:manifest>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "content.xml", content.getBytes("UTF-8"));
        put(zip, "META-INF/manifest.xml", manifest.getBytes("UTF-8"));
        put(zip, "Pictures/dot.gif", GIF);
        zip.finish();
        return out.toByteArray();
    }

    private static void put(com.codename1.io.zip.ZipArchiveOutputStream zip, String name, byte[] b)
            throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(b, 0, b.length);
        zip.closeEntry();
    }

    private static Map<String, byte[]> unzip(byte[] b) throws IOException {
        Map<String, byte[]> m = new HashMap<String, byte[]>();
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(b));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                o.write(buf, 0, n);
            }
            m.put(e.getName(), o.toByteArray());
        }
        return m;
    }

    private static Document read(byte[] b) throws IOException {
        return Document.read(new ByteArrayInputStream(b), Document.Format.ODT);
    }

    private static byte[] write(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        return out.toByteArray();
    }

    @Test
    void uneditedPictureListAndSectionGoBackAsRead() throws IOException {
        Map<String, byte[]> out = unzip(write(read(source())));
        String c = new String(out.get("content.xml"), "UTF-8");
        assertTrue(c.indexOf("<text:list-level-style-image") >= 0, c);
        assertTrue(c.indexOf("xlink:href=\"Pictures/dot.gif\"") >= 0, c);
        assertNotNull(out.get("Pictures/dot.gif"));
        assertTrue(new String(out.get("META-INF/manifest.xml"), "UTF-8").indexOf("Pictures/dot.gif") >= 0);
        assertTrue(c.indexOf("text:name=\"Boxed\"") >= 0, c);
        assertTrue(c.indexOf("fo:background-color=\"#ffcc00\"") >= 0, c);
        // the paragraph after the section is outside it
        assertTrue(c.indexOf("</text:section>") < c.indexOf(">after<"), c);
        assertEquals(1, count(c, "<text:section "), c);
        // and it reads back the same
        Document again = read(write(read(write(read(source())))));
        assertEquals(read(source()).blocks.size(), again.blocks.size());
    }

    @Test
    void editedListFallsBackToTheModel() throws IOException {
        Document d = read(source());
        int at = -1;
        for (int i = 0; i < d.blocks.size(); i++) {
            if (d.blocks.get(i) instanceof Paragraph && !Paragraph.NO_LIST.equals(((Paragraph) d.blocks.get(i)).list)) {
                at = i;
            }
        }
        assertTrue(at >= 0);
        Paragraph p = ((Paragraph) d.blocks.get(at)).withListFormat("*");
        String c = new String(unzip(write(d.withBlock(at, p))).get("content.xml"), "UTF-8");
        assertFalse(c.indexOf("<text:list-level-style-image") >= 0, c);
    }

    @Test
    void columnsOfASectionNestedInAKeptOneSurvive() throws IOException {
        String content = "<office:document-content" + NS + "><office:automatic-styles>"
                + "<style:style style:name=\"Sect1\" style:family=\"section\"><style:section-properties"
                + " fo:background-color=\"#ffcc00\"/></style:style>"
                + "<style:style style:name=\"Sect2\" style:family=\"section\"><style:section-properties>"
                + "<style:columns fo:column-count=\"2\" fo:column-gap=\"0.5cm\"/></style:section-properties>"
                + "</style:style></office:automatic-styles><office:body><office:text>"
                + "<text:section text:style-name=\"Sect1\" text:name=\"Outer\"><text:p>a</text:p>"
                + "<text:section text:style-name=\"Sect2\" text:name=\"Inner\"><text:p>b</text:p>"
                + "</text:section></text:section><text:p>after</text:p>"
                + "</office:text></office:body></office:document-content>";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(bo);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "content.xml", content.getBytes("UTF-8"));
        zip.finish();
        Document d = read(bo.toByteArray());
        boolean twoColumns = false;
        for (int i = 0; i < d.blocks.size(); i++) {
            if (d.blocks.get(i) instanceof SectionBreak && ((SectionBreak) d.blocks.get(i)).page.columns == 2) {
                twoColumns = true;
            }
        }
        assertTrue(twoColumns);
        String c = new String(unzip(write(d)).get("content.xml"), "UTF-8");
        assertTrue(c.indexOf("fo:column-count=\"2\"") >= 0, c);
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }
}
