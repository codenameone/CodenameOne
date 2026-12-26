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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Properties the model holds no form for that an OpenDocument save repeats: the character
/// formatting of an empty paragraph's own style, a horizontal cell's stated writing mode and the
/// area of the base "Standard" style.
class OdtKeptMarkAndCellModeTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:loext=\"urn:org:documentfoundation:names:experimental:office:xmlns:loext:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\"";

    private static final String MARK = "<style:text-properties fo:font-size=\"17pt\" fo:color=\"#123456\"/>";

    private static final String FILL = "<loext:graphic-properties draw:fill-image-width=\"0cm\"/>";

    private static byte[] source() throws IOException {
        String content = "<office:document-content" + NS + "><office:automatic-styles>"
                + "<style:style style:name=\"P1\" style:family=\"paragraph\">" + MARK + "</style:style>"
                + "<style:style style:name=\"ce1\" style:family=\"table-cell\">"
                + "<style:table-cell-properties style:writing-mode=\"page\"/></style:style>"
                + "</office:automatic-styles><office:body><office:text>"
                + "<text:p text:style-name=\"P1\"/>"
                + "<table:table table:name=\"T\"><table:table-column/><table:table-row>"
                + "<table:table-cell table:style-name=\"ce1\"><text:p>x</text:p></table:table-cell>"
                + "</table:table-row></table:table>"
                + "</office:text></office:body></office:document-content>";
        String styles = "<office:document-styles" + NS + "><office:styles>"
                + "<style:style style:name=\"Standard\" style:family=\"paragraph\">" + FILL + "</style:style>"
                + "</office:styles></office:document-styles>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "content.xml", content.getBytes("UTF-8"));
        put(zip, "styles.xml", styles.getBytes("UTF-8"));
        zip.finish();
        return out.toByteArray();
    }

    private static void put(com.codename1.io.zip.ZipArchiveOutputStream zip, String name, byte[] b)
            throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(b, 0, b.length);
        zip.closeEntry();
    }

    private static String part(Document d, String name) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (name.equals(e.getName())) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    o.write(buf, 0, n);
                }
                return new String(o.toByteArray(), "UTF-8");
            }
        }
        throw new IOException("no " + name);
    }

    private static Document read() throws IOException {
        return Document.read(new ByteArrayInputStream(source()), Document.Format.ODT);
    }

    @Test
    void emptyParagraphKeepsItsMarkFormatting() throws IOException {
        Document d = read();
        Paragraph empty = (Paragraph) d.blocks.get(0);
        assertNotNull(empty.keptOdfMarkText());
        String c = part(d, "content.xml");
        assertTrue(c.indexOf(MARK) >= 0, c);
        // once the paragraph has text its runs carry the formatting, so the element goes
        assertNull(empty.withText(RichText.of("typed")).keptOdfMarkText());
    }

    @Test
    void horizontalCellKeepsItsWritingMode() throws IOException {
        Document d = read();
        Table t = (Table) d.blocks.get(1);
        Table.CellFormat f = t.cellFormat(0, 0);
        assertEquals("page", f.getWritingMode());
        assertEquals("page", f.withBorder(1, 0).getWritingMode());
        String c = part(d, "content.xml");
        assertTrue(c.indexOf("style:writing-mode=\"page\"") >= 0, c);
        assertNull(Table.CellFormat.DEFAULT.getWritingMode());
        assertEquals("lr-tb", Table.CellFormat.DEFAULT.withWritingMode("lr-tb").getWritingMode());
        assertNull(Table.CellFormat.DEFAULT.withWritingMode("").getWritingMode());
        assertTrue(f.withTextDirection(Table.CellFormat.TOP_TO_BOTTOM).isVertical());
    }

    @Test
    void standardStyleKeepsItsArea() throws IOException {
        String s = part(read(), "styles.xml");
        assertTrue(s.indexOf("<style:style style:name=\"Standard\" style:family=\"paragraph\">"
                + FILL + "</style:style>") >= 0, s);
    }
}
