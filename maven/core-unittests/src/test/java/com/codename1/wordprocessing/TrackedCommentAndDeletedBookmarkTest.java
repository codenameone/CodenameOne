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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A comment that is itself a tracked insertion survives a Word round trip, and bookmarks inside
/// tracked deleted ODF text are written back inside the deletion.
class TrackedCommentAndDeletedBookmarkTest extends UITestBase {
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

    private static Document commented() {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", new RichText.Builder().append("Hello world",
                TextStyle.DEFAULT).build()));
        List<Comment> comments = new ArrayList<Comment>();
        comments.add(new Comment("c1", "Bob", "2026-01-03", "Note", false, "p1", 0, "p1", 5)
                .withRevision(new Revision("r9", Revision.INSERT, "Bob", "2026-01-03T00:00:00Z")));
        return new Document(blocks, null, "Doc", 10, comments, true);
    }

    @Test
    void insertedCommentSurvivesDocxRoundTrip() throws IOException {
        Document once = read(bytes(commented(), Document.Format.DOCX), Document.Format.DOCX);
        assertEquals(1, once.comments.size());
        Revision r = once.comments.get(0).revision;
        assertNotNull(r);
        assertEquals(Revision.INSERT, r.kind);
        assertEquals("Bob", r.author);
        Document twice = read(bytes(once, Document.Format.DOCX), Document.Format.DOCX);
        assertNotNull(twice.comments.get(0).revision);
        String x = part(once, Document.Format.DOCX, "word/document.xml");
        assertTrue(x.indexOf("<w:ins ") >= 0 && x.indexOf("<w:commentReference") > x.indexOf("<w:ins "), x);
    }

    @Test
    void insertedCommentAcceptAndRejectAfterDocxRead() throws IOException {
        byte[] b = bytes(commented(), Document.Format.DOCX);
        DocumentModel m = new DocumentModel(read(b, Document.Format.DOCX));
        m.acceptRevisions(null);
        assertEquals(1, m.getDocument().comments.size());
        assertNull(m.getDocument().comments.get(0).revision);
        m = new DocumentModel(read(b, Document.Format.DOCX));
        m.rejectRevisions(null);
        assertEquals(0, m.getDocument().comments.size());
    }

    private static final String DEL = "<text:tracked-changes><text:changed-region text:id=\"c1\">"
            + "<text:deletion><office:change-info><dc:creator>Ann</dc:creator>"
            + "<dc:date>2020-01-01T00:00:00</dc:date></office:change-info>"
            + "<text:p>gone <text:bookmark text:name=\"pt\"/>a<text:bookmark-start text:name=\"rg\"/>b"
            + "<text:bookmark-end text:name=\"rg\"/></text:p></text:deletion>"
            + "</text:changed-region></text:tracked-changes>"
            + "<text:p>Keep <text:change text:change-id=\"c1\"/>here</text:p>";

    @Test
    void bookmarksInDeletedTextWriteBackInsideTheDeletion() throws IOException {
        Document d = read(odt("", DEL), Document.Format.ODT);
        String c = part(d, Document.Format.ODT, "content.xml");
        int del = c.indexOf("<text:deletion>");
        int end = c.indexOf("</text:deletion>");
        assertTrue(del >= 0 && end > del, c);
        String region = c.substring(del, end);
        assertTrue(region.indexOf("text:bookmark text:name=\"pt\"") >= 0, c);
        assertTrue(region.indexOf("text:bookmark-start text:name=\"rg\"") >= 0, c);
        assertTrue(region.indexOf("text:bookmark-end text:name=\"rg\"") >= 0, c);
        Document again = read(bytes(d, Document.Format.ODT), Document.Format.ODT);
        String c2 = part(again, Document.Format.ODT, "content.xml");
        assertTrue(c2.indexOf("bookmark-start text:name=\"rg\"") >= 0, c2);
    }
}
