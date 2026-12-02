/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Wrappers the model has no type for survive a save: an untyped inline content control around
/// its runs, a check box control nested in a group around a cell, a bookmark between cells,
/// and a comment's annotation reference run.
class DocxWrapperCarryTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
            + " xmlns:w14=\"http://schemas.microsoft.com/office/word/2010/wordml\"";

    private static Document read(String body) throws IOException {
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"},
                new String[] {"<w:document" + NS + "><w:body>" + body + "</w:body></w:document>"}));
    }

    private static String doc(Document d) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(o.toByteArray()));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (e.getName().equals("word/document.xml")) {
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

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    void untypedInlineControlWrapsItsRunsAsRead() throws IOException {
        String pr = "<w:sdtPr><w:id w:val=\"7\"/><w:citation/></w:sdtPr>";
        Document d = read("<w:p><w:r><w:t xml:space=\"preserve\">See </w:t></w:r><w:sdt>" + pr
                + "<w:sdtContent><w:r><w:t>(Smith)</w:t></w:r></w:sdtContent></w:sdt>"
                + "<w:r><w:t xml:space=\"preserve\"> now</w:t></w:r></w:p>");
        assertEquals("See (Smith) now", ((Paragraph) d.get(0)).text.plainText());
        String s = doc(d);
        assertEquals(1, count(s, "<w:citation/>"), s);
        assertTrue(s.indexOf("See") < s.indexOf("<w:citation/>"), s);
        assertTrue(s.indexOf("(Smith)") < s.indexOf("</w:sdtContent></w:sdt>"), s);
        assertTrue(s.indexOf("</w:sdtContent></w:sdt>") < s.indexOf(" now"), s);
    }

    @Test
    void nestedCheckBoxAroundACellAndRowBookmarkSurvive() throws IOException {
        String box = "<w14:checkbox><w14:checked w14:val=\"1\"/></w14:checkbox>";
        Document d = read("<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/><w:gridCol w:w=\"2000\"/></w:tblGrid>"
                + "<w:tr><w:sdt><w:sdtPr><w:id w:val=\"1\"/><w:group/></w:sdtPr><w:sdtContent>"
                + "<w:sdt><w:sdtPr><w:id w:val=\"2\"/>" + box + "</w:sdtPr><w:sdtContent>"
                + "<w:tc><w:p><w:r><w:t>X</w:t></w:r></w:p></w:tc>"
                + "</w:sdtContent></w:sdt></w:sdtContent></w:sdt>"
                + "<w:tc><w:p><w:r><w:t>Y</w:t></w:r></w:p></w:tc>"
                + "<w:bookmarkStart w:id=\"0\" w:name=\"RowEnd\"/><w:bookmarkEnd w:id=\"0\"/></w:tr></w:tbl>"
                + "<w:p/>");
        String s = doc(d);
        assertEquals(1, count(s, "<w:group/>"), s);
        assertEquals(1, count(s, "<w14:checked"), s);
        assertTrue(s.indexOf("<w:group/>") < s.indexOf("<w14:checked"), s);
        assertTrue(s.indexOf(">X<") < s.indexOf("</w:sdtContent></w:sdt></w:sdtContent></w:sdt>"), s);
        assertTrue(s.indexOf("w:name=\"RowEnd\"") > 0, s);
    }

    @Test
    void annotationRunGoesFirstInTheFirstParagraph() {
        String run = "<w:r><w:rPr><w:rStyle w:val=\"CommentReference\"/></w:rPr><w:annotationRef/></w:r>";
        String raw = "<w:comment w:id=\"0\"><w:p><w:pPr><w:pStyle w:val=\"CommentText\"/></w:pPr>" + run
                + "<w:r><w:t>hi</w:t></w:r></w:p></w:comment>";
        assertEquals(run, DocxReader.annotationRun(raw));
        assertNull(DocxReader.annotationRun("<w:comment><w:p/></w:comment>"));
        assertEquals("<w:p><w:pPr><w:jc w:val=\"left\"/></w:pPr>" + run + "<w:r/></w:p>",
                DocxWriter.withAnnotationRun("<w:p><w:pPr><w:jc w:val=\"left\"/></w:pPr><w:r/></w:p>", run));
        assertEquals("<w:p>" + run + "</w:p>", DocxWriter.withAnnotationRun("<w:p/>", run));
        assertEquals("<w:p/>", DocxWriter.withAnnotationRun("<w:p/>", null));
    }
}
