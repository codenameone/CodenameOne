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

/// A tracked insertion that holds only a comment (tdf115815): no run carries it, so the comment
/// does. It writes back as a change region around the annotation (ODF) and an inserted
/// reference run (Word); accepting keeps the comment and rejecting removes it.
class OdtInsertedCommentTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\""
            + " xmlns:loext=\"urn:org:documentfoundation:names:experimental:office:xmlns:loext:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\"";

    private static byte[] odt(String auto, String body) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "META-INF/manifest.xml", ("<manifest:manifest xmlns:manifest="
                + "\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\">"
                + "<manifest:file-entry manifest:full-path=\"/\" manifest:media-type="
                + "\"application/vnd.oasis.opendocument.text\"/></manifest:manifest>").getBytes("UTF-8"));
        put(zip, "content.xml", ("<office:document-content" + NS + "><office:automatic-styles>" + auto
                + "</office:automatic-styles><office:body><office:text>" + body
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

    private static byte[] bytes(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return out.toByteArray();
    }

    private static String part(Document d, Document.Format f, String name) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(bytes(d, f)));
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

    private static Document read(byte[] b, Document.Format f) throws IOException {
        return Document.read(new ByteArrayInputStream(b), f);
    }

    private static final String SRC = "<text:tracked-changes><text:changed-region text:id=\"c1\">"
            + "<text:insertion><office:change-info><dc:creator>Ann</dc:creator>"
            + "<dc:date>2020-01-01T00:00:00</dc:date></office:change-info></text:insertion>"
            + "</text:changed-region></text:tracked-changes>"
            + "<text:p>Lorem <text:change-start text:change-id=\"c1\"/><office:annotation"
            + " office:name=\"a\"><dc:creator>Ann</dc:creator><text:p>note</text:p>"
            + "</office:annotation><office:annotation-end office:name=\"a\"/>"
            + "<text:change-end text:change-id=\"c1\"/>ipsum</text:p>";

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    void readsTheInsertionOnTheComment() throws IOException {
        Document d = read(odt("", SRC), Document.Format.ODT);
        assertEquals(1, d.comments.size());
        Revision r = d.comments.get(0).revision;
        assertNotNull(r);
        assertEquals(Revision.INSERT, r.kind);
        assertEquals("Ann", r.author);
        Paragraph p = (Paragraph) d.blocks.get(0);
        assertNull(p.text.styleAt(0).revision);
    }

    @Test
    void odtWritesTheRegionAroundTheAnnotation() throws IOException {
        Document d = read(odt("", SRC), Document.Format.ODT);
        String c = part(d, Document.Format.ODT, "content.xml");
        assertEquals(1, count(c, "<text:insertion>"), c);
        int start = c.indexOf("<text:change-start");
        int note = c.indexOf("<office:annotation ");
        int end = c.indexOf("<text:change-end");
        assertTrue(start >= 0 && start < note && note < end, c);
        Document back = read(bytes(d, Document.Format.ODT), Document.Format.ODT);
        assertNotNull(back.comments.get(0).revision);
    }

    @Test
    void docxWrapsTheReferenceRunInAnInsertion() throws IOException {
        Document d = read(odt("", SRC), Document.Format.ODT);
        String x = part(d, Document.Format.DOCX, "word/document.xml");
        int ins = x.indexOf("<w:ins ");
        int ref = x.indexOf("<w:commentReference");
        assertTrue(ins >= 0 && ins < ref && x.indexOf("</w:ins>", ref) > ref, x);
        assertTrue(x.indexOf("w:author=\"Ann\"", ins) > ins, x);
    }

    @Test
    void acceptingKeepsTheComment() throws IOException {
        DocumentModel m = new DocumentModel(read(odt("", SRC), Document.Format.ODT));
        assertTrue(m.acceptRevisions(null) > 0);
        Document d = m.getDocument();
        assertEquals(1, d.comments.size());
        assertNull(d.comments.get(0).revision);
        String c = part(d, Document.Format.ODT, "content.xml");
        assertTrue(c.indexOf("<text:change-start") < 0, c);
    }

    @Test
    void rejectingRemovesTheComment() throws IOException {
        DocumentModel m = new DocumentModel(read(odt("", SRC), Document.Format.ODT));
        assertTrue(m.rejectRevisions(null) > 0);
        assertEquals(0, m.getDocument().comments.size());
        assertEquals("Lorem ipsum", ((Paragraph) m.getDocument().blocks.get(0)).text.plainText());
    }

    @Test
    void anEditedCommentKeepsItsInsertion() throws IOException {
        DocumentModel m = new DocumentModel(read(odt("", SRC), Document.Format.ODT));
        m.setCommentResolved(m.getDocument().comments.get(0).id, true);
        String c = part(m.getDocument(), Document.Format.ODT, "content.xml");
        assertEquals(1, count(c, "<text:insertion>"), c);
        assertTrue(c.indexOf("loext:resolved=\"true\"") > c.indexOf("<text:change-start"), c);
    }
}
