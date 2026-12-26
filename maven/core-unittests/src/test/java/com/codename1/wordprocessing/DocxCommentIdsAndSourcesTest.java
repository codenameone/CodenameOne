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

import com.codename1.impl.office.PackagePassthrough;
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Word's durable comment ids and UTC dates are model data written back in `commentsIds.xml`
/// and `commentsExtensible.xml`; a bibliography source keeps every part of its element until it
/// is changed; a notes part's continuation notice survives a save.
class DocxCommentIdsAndSourcesTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
            + " xmlns:w14=\"http://schemas.microsoft.com/office/word/2010/wordml\"";
    private static final String DOC = "<w:document" + NS + "><w:body><w:p><w:commentRangeStart w:id=\"0\"/>"
            + "<w:r><w:t>Hello</w:t></w:r><w:commentRangeEnd w:id=\"0\"/><w:r><w:commentReference w:id=\"0\"/>"
            + "</w:r></w:p></w:body></w:document>";
    private static final String COMMENTS = "<w:comments" + NS + "><w:comment w:id=\"0\" w:author=\"A\">"
            + "<w:p w14:paraId=\"11112222\"><w:r><w:t>Note</w:t></w:r></w:p></w:comment></w:comments>";
    private static final String IDS = "<w16cid:commentsIds xmlns:w16cid=\"http://schemas.microsoft.com/office/"
            + "word/2016/wordml/cid\"><w16cid:commentId w16cid:paraId=\"11112222\" w16cid:durableId=\"241F501B\"/>"
            + "</w16cid:commentsIds>";
    private static final String EXT = "<w16cex:commentsExtensible xmlns:w16cex=\"http://schemas.microsoft.com/"
            + "office/word/2018/wordml/cex\"><w16cex:commentExtensible w16cex:durableId=\"241F501B\""
            + " w16cex:dateUtc=\"2021-04-12T20:02:00Z\"/></w16cex:commentsExtensible>";
    private static final String BIB = "http://schemas.openxmlformats.org/officeDocument/2006/bibliography";
    private static final String SOURCES = "<b:Sources xmlns:b=\"" + BIB + "\"><b:Source><b:Tag>Doe20</b:Tag>"
            + "<b:SourceType>Book</b:SourceType><b:Guid>{ABC}</b:Guid><b:Author><b:Author><b:NameList><b:Person>"
            + "<b:Last>Doe</b:Last><b:First>Jane</b:First></b:Person></b:NameList></b:Author></b:Author>"
            + "<b:Title>Things</b:Title><b:City>Paris</b:City></b:Source></b:Sources>";

    private static Document read() throws IOException {
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml", "word/comments.xml",
                "word/commentsIds.xml", "word/commentsExtensible.xml", "customXml/item1.xml"},
                new String[] {DOC, COMMENTS, IDS, EXT, SOURCES}));
    }

    private static byte[] write(Document d) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        return o.toByteArray();
    }

    private static String part(byte[] zip, String name) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (e.getName().equals(name)) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        return null;
    }

    @Test
    void readsAndWritesDurableIdsAndUtcDates() throws IOException {
        Document d = read();
        Comment c = d.comments.get(0);
        assertEquals("241F501B", c.durableId);
        assertEquals("2021-04-12T20:02:00Z", c.dateUtc);
        byte[] out = write(d);
        assertTrue(part(out, "word/commentsIds.xml").indexOf("w16cid:durableId=\"241F501B\"") > 0);
        assertTrue(part(out, "word/commentsExtensible.xml").indexOf("w16cex:dateUtc=\"2021-04-12T20:02:00Z\"") > 0);
        assertTrue(part(out, "word/_rels/document.xml.rels").indexOf("relationships/commentsIds") > 0);
        Comment again = DocxFormatTest.read(out).comments.get(0);
        assertEquals("241F501B", again.durableId);
        assertEquals("2021-04-12T20:02:00Z", again.dateUtc);
    }

    @Test
    void durableIdSurvivesResolvingAndIsAbsentForNewComments() {
        Comment c = new Comment("c1", "A", null, "x", false, "p1", 0, "p1", 1);
        assertNull(c.durableId);
        Comment d = c.withDurableId("0000ABCD", null).withResolved(true).withParent("c0");
        assertEquals("0000ABCD", d.durableId);
        assertTrue(d.resolved);
        assertFalse(c.equals(c.withDurableId("0000ABCD", null)));
    }

    @Test
    void anUnchangedSourceKeepsEveryPartAndAChangedOneFallsBackToTheModel() throws IOException {
        Document d = read();
        String sources = part(write(d), "customXml/item1.xml");
        assertTrue(sources.indexOf("<b:Guid>{ABC}</b:Guid>") > 0, sources);
        assertTrue(sources.indexOf("<b:City>Paris</b:City>") > 0);
        assertTrue(sources.indexOf("<b:First>Jane</b:First>") > 0);
        Source s = d.sources.get(0);
        Source changed = new Source(s.tag, s.type, s.author, "Other things", s.year, s.publisher, s.url);
        assertNull(changed.markup);
        assertTrue(s.equals(s.withMarkup(null)));
    }

    @Test
    void bibliographyOnlyRefusesForeignMarkup() {
        assertTrue(DocxReader.bibliographyOnly("<b:Source><b:Tag>x</b:Tag></b:Source>"));
        assertFalse(DocxReader.bibliographyOnly("<b:Source><x:Tag>x</x:Tag></b:Source>"));
        assertFalse(DocxReader.bibliographyOnly("<b:Source xmlns:x=\"u\"></b:Source>"));
    }

    @Test
    void continuationNoticeIsPutAfterTheContinuationSeparator() {
        String src = "<w:footnotes" + NS + "><w:footnote w:type=\"separator\" w:id=\"-1\"/>"
                + "<w:footnote w:type=\"continuationSeparator\" w:id=\"0\"/>"
                + "<w:footnote w:type=\"continuationNotice\" w:id=\"1\"><w:p w14:paraId=\"1\"><w:r><w:t>more</w:t>"
                + "</w:r></w:p></w:footnote></w:footnotes>";
        String out = "<w:footnotes" + NS + "><w:footnote w:type=\"separator\" w:id=\"-1\"/>"
                + "<w:footnote w:type=\"continuationSeparator\" w:id=\"0\"/><w:footnote w:id=\"1\"><w:p/>"
                + "</w:footnote></w:footnotes>";
        String r = PackagePassthrough.continuationNotice(src, out);
        assertTrue(r.indexOf("<w:footnote w:type=\"continuationNotice\" w:id=\"2\"><w:p><w:r><w:t>more") > 0, r);
        assertEquals(r, PackagePassthrough.continuationNotice(src, r));
    }

    @Test
    void unreferencedNotesAreKeptUnderUnusedIds() {
        String src = "<w:footnotes" + NS + "><w:footnote w:type=\"separator\" w:id=\"-1\"/>"
                + "<w:footnote w:id=\"1\"><w:p><w:r><w:t>used</w:t></w:r></w:p></w:footnote>"
                + "<w:footnote w:id=\"5\"><w:p w14:paraId=\"7\"><w:r><w:t>orphan</w:t></w:r></w:p></w:footnote>"
                + "</w:footnotes>";
        String main = "<w:body><w:p><w:r><w:footnoteReference w:id=\"1\"/></w:r></w:p></w:body>";
        String out = "<w:footnotes" + NS + "><w:footnote w:type=\"separator\" w:id=\"-1\"/>"
                + "<w:footnote w:id=\"1\"><w:p><w:r><w:t>used</w:t></w:r></w:p></w:footnote></w:footnotes>";
        String r = PackagePassthrough.orphanNotes(src, out, main, "footnote");
        assertTrue(r.endsWith("<w:footnote w:id=\"2\"><w:p><w:r><w:t>orphan</w:t></w:r></w:p></w:footnote>"
                + "</w:footnotes>"), r);
        assertEquals(r.indexOf("used"), r.lastIndexOf("used"));
        // every note referenced: nothing to add
        assertEquals(out, PackagePassthrough.orphanNotes(out, out, main, "footnote"));
    }

    @Test
    void commentReferenceRunPropertiesAreKeptPerComment() throws IOException {
        String doc = "<w:body><w:p><w:r><w:t>A</w:t></w:r><w:r><w:rPr><w:u w:val=\"double\"/>"
                + "</w:rPr><w:commentReference w:id=\"0\"/></w:r><w:r><w:rPr><w:b/></w:rPr>"
                + "<w:t>x</w:t></w:r><w:r><w:commentReference w:id=\"1\"/></w:r></w:p></w:body>";
        java.util.Map<String, String> m = DocxReader.commentReferenceProperties(doc.getBytes("UTF-8"));
        assertEquals("<w:rPr><w:u w:val=\"double\"/></w:rPr>", m.get("c0"));
        // the bold belongs to an earlier, closed run, not to the second reference
        assertNull(m.get("c1"));
        assertNull(DocxReader.commentReferenceProperties("<w:body/>".getBytes("UTF-8")));
    }
}
