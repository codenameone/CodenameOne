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
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A field or a note inside a tracked ODF deletion is read as itself, carrying the deletion,
/// and written back inside one deletion region with the text deleted around it.
class OdtDeletedObjectsTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\"";

    private static byte[] odt(String body) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "META-INF/manifest.xml", ("<manifest:manifest xmlns:manifest="
                + "\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\">"
                + "<manifest:file-entry manifest:full-path=\"/\" manifest:media-type="
                + "\"application/vnd.oasis.opendocument.text\"/></manifest:manifest>").getBytes("UTF-8"));
        put(zip, "content.xml", ("<office:document-content" + NS + "><office:body><office:text>" + body
                + "</office:text></office:body></office:document-content>").getBytes("UTF-8"));
        zip.finish();
        return out.toByteArray();
    }

    private static void put(com.codename1.io.zip.ZipArchiveOutputStream zip, String name, byte[] b)
            throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(b, 0, b.length);
        zip.closeEntry();
    }

    private static final String DELETED = "<text:tracked-changes><text:changed-region text:id=\"c1\">"
            + "<text:deletion><office:change-info><dc:creator>Ann</dc:creator>"
            + "<dc:date>2020-01-01T00:00:00</dc:date></office:change-info>"
            + "<text:p>page <text:page-number text:select-page=\"current\">3</text:page-number>"
            + " end<text:note text:id=\"n1\" text:note-class=\"footnote\"><text:note-citation>1</text:note-citation>"
            + "<text:note-body><text:p>gone note</text:p></text:note-body></text:note></text:p>"
            + "</text:deletion></text:changed-region></text:tracked-changes>"
            + "<text:p>Keep <text:change text:change-id=\"c1\"/>this</text:p>";

    private static int[] objects(Document d) {
        int fields = 0;
        int notes = 0;
        for (Block b : d.blocks) {
            if (!(b instanceof Paragraph)) {
                continue;
            }
            RichText t = ((Paragraph) b).text;
            for (int i = 0; i < t.runCount(); i++) {
                Inline o = t.runObject(i);
                Revision r = t.runStyle(i).revision;
                if (o == null || r == null || !r.isDeletion()) {
                    continue;
                }
                if (o instanceof Field) {
                    fields++;
                } else if (o instanceof Note) {
                    notes++;
                }
            }
        }
        return new int[] {fields, notes};
    }

    @Test
    void deletedFieldAndNoteStayObjects() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(odt(DELETED)), Document.Format.ODT);
        int[] once = objects(d);
        assertEquals(1, once[0], "deleted field");
        assertEquals(1, once[1], "deleted note");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        String xml = content(out.toByteArray());
        int del = xml.indexOf("<text:deletion>");
        assertTrue(del >= 0, xml);
        assertEquals(del, xml.lastIndexOf("<text:deletion>"), "one region: " + xml);
        int end = xml.indexOf("</text:deletion>");
        assertTrue(xml.indexOf("<text:page-number", del) > del && xml.indexOf("<text:page-number", del) < end, xml);
        assertTrue(xml.indexOf("<text:note ", del) > del && xml.indexOf("<text:note ", del) < end, xml);
        Document again = Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.ODT);
        int[] twice = objects(again);
        assertEquals(1, twice[0]);
        assertEquals(1, twice[1]);
    }

    private static String content(byte[] odt) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(odt));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("content.xml".equals(e.getName())) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        return "";
    }
}
