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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A Word field whose code runs over two paragraphs (an IF whose condition ends in the next
/// one), carried as read while its marks stay in place, and given up for its result text when
/// an edit moves them.
class DocxFieldCodeSpanTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
    private static final String BODY = "<w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r>"
            + "<w:instrText xml:space=\"preserve\"> IF </w:instrText></w:r><w:r><w:fldChar "
            + "w:fldCharType=\"begin\"/></w:r><w:r><w:instrText> DOCPROPERTY Test </w:instrText></w:r>"
            + "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:instrText>value</w:instrText>"
            + "</w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p><w:p><w:r><w:instrText "
            + "xml:space=\"preserve\"> = \"\" \"yes\" \"no\" </w:instrText></w:r><w:r><w:fldChar "
            + "w:fldCharType=\"separate\"/></w:r><w:r><w:t>shown</w:t></w:r><w:r><w:fldChar "
            + "w:fldCharType=\"end\"/></w:r></w:p>";

    private static Document read(String body) throws IOException {
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"},
                new String[] {"<w:document" + NS + "><w:body>" + body + "</w:body></w:document>"}));
    }

    private static String document(Document d) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(o.toByteArray()));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("word/document.xml".equals(e.getName())) {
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
    void carriesTheCodeAcrossTheParagraphBoundary() throws IOException {
        Document d = read(BODY);
        assertEquals("shown", d.plainText().trim());
        String doc = document(d);
        assertEquals(2, count(doc, "w:fldCharType=\"begin\""), doc);
        assertEquals(2, count(doc, "w:fldCharType=\"separate\""), doc);
        assertEquals(2, count(doc, "w:fldCharType=\"end\""), doc);
        assertTrue(doc.indexOf("DOCPROPERTY Test") >= 0 && doc.indexOf("\"yes\"") >= 0, doc);
        int split = doc.indexOf("</w:p><w:p>");
        assertTrue(split > 0 && doc.indexOf("DOCPROPERTY") < split, doc);
        assertTrue(doc.indexOf(" = ") > split, doc);
        assertTrue(doc.lastIndexOf("separate") < doc.indexOf(">shown<"), doc);
    }

    @Test
    void anEditThatMovesAMarkFallsBackToTheResult() throws IOException {
        Document d = read(BODY);
        Set<FieldMark> ok = new HashSet<FieldMark>();
        DocxWriter.spanMarks(d.blocks, ok);
        assertEquals(3, ok.size());
        List<Block> edited = new ArrayList<Block>(d.blocks);
        edited.add(1, edited.get(0));
        ok.clear();
        DocxWriter.spanMarks(edited, ok);
        assertTrue(ok.isEmpty());
        edited.remove(1);
        edited.remove(0);
        DocxWriter.spanMarks(edited, ok);
        assertTrue(ok.isEmpty());
    }

    @Test
    void codeThatNeverReachesItsSeparatorReadsAsBefore() throws IOException {
        Document d = read("<w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText>"
                + " IF </w:instrText></w:r></w:p><w:p><w:r><w:t>plain</w:t></w:r></w:p>");
        assertEquals("plain", d.plainText().trim());
        String doc = document(d);
        assertEquals(0, count(doc, "w:fldCharType=\"begin\""), doc);
        assertTrue(doc.indexOf(">plain<") >= 0, doc);
    }

    @Test
    void keepsAnEndWhoseBeginIsGone() throws IOException {
        String doc = document(read("<w:p><w:r><w:t>a</w:t></w:r><w:r><w:fldChar "
                + "w:fldCharType=\"end\"/></w:r></w:p>"));
        assertEquals(1, count(doc, "w:fldCharType=\"end\""), doc);
        assertEquals(0, count(doc, "w:fldCharType=\"begin\""), doc);
    }
}
