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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// OpenDocument markup the model does not hold -- a cell's background picture, the data style
/// that formats a cell or a field -- is carried with what names it.
class OdtCarriedStylesTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\""
            + " xmlns:number=\"urn:oasis:names:tc:opendocument:xmlns:datastyle:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\"";

    private static byte[] source() throws IOException {
        // the data styles come last, as LibreOffice writes them
        String content = "<office:document-content" + NS + "><office:automatic-styles>"
                + "<style:style style:name=\"T.A1\" style:family=\"table-cell\" style:data-style-name=\"N7\">"
                + "<style:table-cell-properties fo:background-color=\"#ff0000\"><style:background-image"
                + " xlink:href=\"Pictures/bg.png\" xlink:type=\"simple\"/></style:table-cell-properties>"
                + "</style:style>"
                + "<number:number-style style:name=\"N7\"><number:number number:decimal-places=\"3\""
                + " number:min-integer-digits=\"1\"/></number:number-style>"
                + "<number:date-style style:name=\"N37\"><number:day number:style=\"long\"/>"
                + "<number:text>.</number:text><number:year/></number:date-style>"
                + "</office:automatic-styles><office:body><office:text>"
                + "<table:table table:name=\"T\"><table:table-column/><table:table-row>"
                + "<table:table-cell table:style-name=\"T.A1\"><text:p>1.000</text:p></table:table-cell>"
                + "</table:table-row></table:table>"
                + "<text:p>On <text:date style:data-style-name=\"N37\" text:fixed=\"true\">02.2026</text:date></text:p>"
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

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    void cellPictureAndDataStylesAreCarried() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(source()), Document.Format.ODT);
        String c = content(d);
        assertTrue(c.indexOf("<style:background-image xlink:href=\"Pictures/bg.png\"") >= 0, c);
        assertTrue(c.indexOf("fo:background-color=\"#ff0000\"") >= 0, c);
        assertTrue(c.indexOf("style:family=\"table-cell\" style:data-style-name=\"N7\"") >= 0, c);
        assertTrue(c.indexOf("<text:date text:fixed=\"true\" style:data-style-name=\"N37\"") >= 0, c);
        // each data style is defined exactly once, with its real values
        assertEquals(1, count(c, "<number:number-style style:name=\"N7\">"), c);
        assertTrue(c.indexOf("number:decimal-places=\"3\"") >= 0, c);
        assertEquals(1, count(c, "<number:date-style style:name=\"N37\">"), c);
    }

    @Test
    void editsFallBackToTheModel() {
        Table.CellFormat f = Table.CellFormat.DEFAULT.withOdfChildren("<style:background-image/>")
                .withOdfDataStyle("N1", "<number:number-style style:name=\"N1\"/>");
        assertEquals("", f.withShading(0x00ff00).odfChildren);
        assertEquals("N1", f.withShading(0x00ff00).odfDataStyleName);
        assertEquals("<style:background-image/>", f.withMargin(3).odfChildren);
        assertNotEquals(Table.CellFormat.DEFAULT, f);
        Field field = new Field("DATE", "x", false).withOdfDataStyle("N2", "<number:date-style/>");
        assertEquals("N2", field.withResult("y").odfDataStyleName);
        assertNull(field.withInstruction("TIME").odfDataStyleName);
    }
}
