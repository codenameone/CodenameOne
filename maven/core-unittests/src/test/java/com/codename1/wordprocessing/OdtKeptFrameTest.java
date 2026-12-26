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

/// An unedited OpenDocument frame is written back as it was read.
class OdtKeptFrameTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\"";

    // a 1x1 PNG
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13,
        'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0, 0x1f, 0x15, (byte) 0xc4,
        (byte) 0x89, 0, 0, 0, 10, 'I', 'D', 'A', 'T', 0x78, (byte) 0x9c, 0x63, 0, 1, 0, 0, 5, 0, 1,
        0x0d, 0x0a, 0x2d, (byte) 0xb4, 0, 0, 0, 0, 'I', 'E', 'N', 'D', (byte) 0xae, 0x42, 0x60,
        (byte) 0x82};

    // the source uses the names this writer makes: fr1, P1 and Pictures/image0.png
    private static byte[] source() throws IOException {
        String content = "<office:document-content" + NS + "><office:automatic-styles>"
                + "<style:style style:name=\"fr1\" style:family=\"graphic\"><style:graphic-properties"
                + " fo:border=\"0.5pt solid #ff0000\" style:mirror=\"none\"/></style:style>"
                + "<style:style style:name=\"P1\" style:family=\"paragraph\"><style:paragraph-properties"
                + " fo:text-align=\"center\"/></style:style>"
                + "</office:automatic-styles><office:body><office:text>"
                + "<text:p>Before<draw:frame draw:style-name=\"fr1\" draw:name=\"Kept\""
                + " text:anchor-type=\"char\" svg:width=\"40pt\" svg:height=\"30pt\">"
                + "<draw:image xlink:href=\"Pictures/image0.png\" xlink:type=\"simple\"/></draw:frame></text:p>"
                + "<text:p><draw:frame draw:name=\"Box\" text:anchor-type=\"paragraph\" svg:width=\"90pt\">"
                + "<draw:text-box fo:min-height=\"20pt\"><text:p text:style-name=\"P1\">boxed</text:p>"
                + "</draw:text-box></draw:frame></text:p>"
                + "</office:text></office:body></office:document-content>";
        String manifest = "<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:"
                + "manifest:1.0\"><manifest:file-entry manifest:full-path=\"Pictures/image0.png\""
                + " manifest:media-type=\"image/png\"/></manifest:manifest>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "content.xml", content.getBytes("UTF-8"));
        put(zip, "META-INF/manifest.xml", manifest.getBytes("UTF-8"));
        put(zip, "Pictures/image0.png", PNG);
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
    void uneditedFramesGoBackVerbatimWithTheirStylesAndPictures() throws IOException {
        Document r = read(source());
        // a new picture claims the writer's own names: neither may meet the kept ones
        java.util.List<Block> blocks = new java.util.ArrayList<Block>();
        blocks.add(new Paragraph("n", RichText.of(new Picture("new", PNG, "image/png", 10, 10,
                "added"), TextStyle.DEFAULT)));
        for (int i = 0; i < r.size(); i++) {
            blocks.add(r.get(i));
        }
        Document d = new Document(blocks, null, null, 1000);
        Map<String, byte[]> out = unzip(write(d));
        String c = new String(out.get("content.xml"), "UTF-8");
        assertTrue(c.contains("draw:name=\"Kept\" text:anchor-type=\"char\" svg:width=\"40pt\""), c);
        assertTrue(c.contains("<style:style style:name=\"cn1o-fr1\" style:family=\"graphic\">"
                + "<style:graphic-properties fo:border=\"0.5pt solid #ff0000\" style:mirror=\"none\"/>"), c);
        assertTrue(c.contains("draw:style-name=\"cn1o-fr1\""), c);
        assertTrue(c.contains("<draw:text-box fo:min-height=\"20pt\"><text:p text:style-name=\"cn1o-P1\">"
                + "boxed</text:p>"), c);
        assertTrue(c.contains("style:name=\"cn1o-P1\""), c);
        String m = new String(out.get("META-INF/manifest.xml"), "UTF-8");
        int pictures = 0;
        for (String name : out.keySet()) {
            if (name.startsWith("Pictures/")) {
                pictures++;
                assertTrue(c.contains("\"" + name + "\""), name);
                assertTrue(m.contains("manifest:full-path=\"" + name + "\""), name);
            }
        }
        assertEquals(2, pictures);
        // reading the written file back finds both frames again
        Document again = read(write(read(write(d))));
        assertTrue(again.plainText().contains("Before"));
    }

    @Test
    void anEditedFrameIsWrittenFromTheModel() throws IOException {
        Document d = read(source());
        Picture kept = null;
        RichText t = ((Paragraph) d.get(0)).text;
        for (int i = 0; i < t.length(); i++) {
            Inline o = t.objectAt(i);
            if (o instanceof Picture) {
                kept = (Picture) o;
            }
        }
        assertNotNull(kept);
        assertNotNull(kept.odfKept);
        Picture edited = kept.withSize(80, 60);
        assertEquals(null, edited.odfKept);
        Paragraph p = new Paragraph("e", RichText.of(edited, TextStyle.DEFAULT));
        Document e = new Document(new java.util.ArrayList<Block>(java.util.Arrays.asList((Block) p)),
                null, null, 1);
        String c = new String(unzip(write(e)).get("content.xml"), "UTF-8");
        assertFalse(c.contains("draw:name=\"Kept\""), c);
        assertTrue(c.contains("svg:width=\"80pt\""), c);
    }

    @Test
    void deeplyNestedTextBoxesStayLinear() throws IOException {
        StringBuilder inner = new StringBuilder();
        int depth = 400;
        for (int i = 0; i < depth; i++) {
            inner.append("<draw:frame svg:width=\"10pt\" svg:height=\"10pt\"><draw:text-box>");
        }
        inner.append("<text:p>deep</text:p>");
        for (int i = 0; i < depth; i++) {
            inner.append("</draw:text-box></draw:frame>");
        }
        String content = "<office:document-content" + NS + "><office:body><office:text><text:p>"
                + inner + "</text:p></office:text></office:body></office:document-content>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "content.xml", content.getBytes("UTF-8"));
        zip.finish();
        String c = new String(unzip(write(read(out.toByteArray()))).get("content.xml"), "UTF-8");
        int frames = 0;
        for (int i = c.indexOf("<draw:frame"); i >= 0; i = c.indexOf("<draw:frame", i + 1)) {
            frames++;
        }
        assertEquals(depth, frames);
    }
}
