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
import com.codename1.util.Base64;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// A bookmark around a paragraph that holds only a picture goes back with it, as
/// tdf143269's `_GoBack` around a lone object did not.
class OdtPictureBookmarkTest extends UITestBase {
    private static final String PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==";

    private static byte[] source() throws IOException {
        String content = "<office:document-content"
                + " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
                + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
                + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
                + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\""
                + " xmlns:xlink=\"http://www.w3.org/1999/xlink\"><office:body><office:text>"
                + "<text:p>before</text:p>"
                + "<text:p><text:bookmark-start text:name=\"_GoBack\"/><draw:frame"
                + " text:anchor-type=\"as-char\" svg:width=\"2cm\" svg:height=\"2cm\">"
                + "<draw:image xlink:href=\"Pictures/a.png\"/></draw:frame>"
                + "<text:bookmark-end text:name=\"_GoBack\"/></text:p>"
                + "</office:text></office:body></office:document-content>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "content.xml", content.getBytes("UTF-8"));
        put(zip, "Pictures/a.png", Base64.decode(PNG.getBytes("UTF-8")));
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
    void bookmarkAroundALonePictureIsKept() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(source()), Document.Format.ODT);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()));
        String c = null;
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("content.xml".equals(e.getName())) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    o.write(buf, 0, n);
                }
                c = new String(o.toByteArray(), "UTF-8");
            }
        }
        assertTrue(c != null && c.indexOf("<text:bookmark-start text:name=\"_GoBack\"/>") >= 0, c);
        assertTrue(c.indexOf("<text:bookmark-end text:name=\"_GoBack\"/>") >= 0, c);
        assertTrue(c.indexOf("<draw:image") >= 0, c);
    }
}
