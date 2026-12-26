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
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A tracked formatting change (ODF `text:format-change`, Word `w:rPrChange`) is a change of
/// format over text that stays: it reads as one, writes as one in both formats, and neither
/// accepting nor rejecting it removes the text.
class OdtFormatChangeTest extends UITestBase {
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
            + "<text:format-change><office:change-info><dc:creator>Ann</dc:creator>"
            + "<dc:date>2020-01-01T00:00:00</dc:date></office:change-info></text:format-change>"
            + "</text:changed-region></text:tracked-changes>"
            + "<text:p>Keep <text:change-start text:change-id=\"c1\"/>bold<text:change-end"
            + " text:change-id=\"c1\"/> here</text:p>";

    private static Revision revisionOf(Document d, String word) {
        Paragraph p = (Paragraph) d.blocks.get(0);
        int at = p.text.plainText().indexOf(word);
        return p.text.styleAt(at).revision;
    }

    @Test
    void readsAsAFormattingChange() throws IOException {
        Document d = read(odt("", SRC), Document.Format.ODT);
        Revision r = revisionOf(d, "bold");
        assertNotNull(r);
        assertEquals(Revision.PROPERTY_CHANGE, r.kind);
        assertEquals("Ann", r.author);
    }

    @Test
    void writesFormatChangeNotInsertion() throws IOException {
        Document d = read(odt("", SRC), Document.Format.ODT);
        String c = part(d, Document.Format.ODT, "content.xml");
        assertTrue(c.indexOf("<text:format-change>") >= 0, c);
        assertTrue(c.indexOf("<text:insertion>") < 0, c);
        Document back = read(bytes(d, Document.Format.ODT), Document.Format.ODT);
        assertEquals(Revision.PROPERTY_CHANGE, revisionOf(back, "bold").kind);
    }

    @Test
    void docxWritesRunPropertyChangeNotInsertion() throws IOException {
        Document d = read(odt("", SRC), Document.Format.ODT);
        String x = part(d, Document.Format.DOCX, "word/document.xml");
        assertTrue(x.indexOf("<w:rPrChange") >= 0, x);
        assertTrue(x.indexOf("<w:ins ") < 0, x);
    }

    @Test
    void rejectingKeepsTheText() throws IOException {
        DocumentModel m = new DocumentModel(read(odt("", SRC), Document.Format.ODT));
        m.rejectRevisions(null);
        assertEquals("Keep bold here", m.getDocument().plainText().trim());
        assertEquals(null, revisionOf(m.getDocument(), "bold"));
    }

    @Test
    void acceptingKeepsTheText() throws IOException {
        DocumentModel m = new DocumentModel(read(odt("", SRC), Document.Format.ODT));
        m.acceptRevisions(null);
        assertEquals("Keep bold here", m.getDocument().plainText().trim());
        assertEquals(null, revisionOf(m.getDocument(), "bold"));
    }

    /// A plain document whose word "bold" carries a formatting change made in the model.
    private static Document modelChange() throws IOException {
        Document d = read(odt("", "<text:p>Keep bold here</text:p>"), Document.Format.ODT);
        Paragraph p = (Paragraph) d.blocks.get(0);
        final Revision r = new Revision("7", Revision.PROPERTY_CHANGE, "Ann", "2020-01-01T00:00:00");
        RichText t = p.text.restyle(5, 9, new RichText.StyleMapper() {
            public TextStyle map(TextStyle style) {
                return style.withRevision(r).withBold(true);
            }
        });
        java.util.List<Block> blocks = new java.util.ArrayList<Block>(d.blocks);
        blocks.set(0, p.withText(t));
        return d.withBlocks(blocks);
    }

    @Test
    void rejectingAModelFormatChangeKeepsTheText() throws IOException {
        DocumentModel m = new DocumentModel(modelChange());
        m.rejectRevisions(null);
        assertEquals("Keep bold here", m.getDocument().plainText().trim());
        assertEquals(null, revisionOf(m.getDocument(), "bold"));
    }

    @Test
    void modelFormatChangeWritesAsAChangeInBothFormats() throws IOException {
        Document d = modelChange();
        String x = part(d, Document.Format.DOCX, "word/document.xml");
        assertTrue(x.indexOf("<w:rPrChange") >= 0 && x.indexOf("<w:ins ") < 0, x);
        String c = part(d, Document.Format.ODT, "content.xml");
        assertTrue(c.indexOf("<text:format-change>") >= 0 && c.indexOf("<text:insertion>") < 0, c);
    }

    @Test
    void docxRejectOfAModelFormatChangeKeepsText() throws IOException {
        // a run carrying a formatting change written to Word and read back keeps its text when
        // the change is rejected there too
        Document d = read(odt("", SRC), Document.Format.ODT);
        DocumentModel m = new DocumentModel(read(bytes(d, Document.Format.DOCX), Document.Format.DOCX));
        m.rejectRevisions(null);
        assertEquals("Keep bold here", m.getDocument().plainText().trim());
    }
}
