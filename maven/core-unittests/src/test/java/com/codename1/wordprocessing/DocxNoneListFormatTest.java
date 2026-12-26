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

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// A list level with no label is `w:numFmt none` in DOCX, both ways.
class DocxNoneListFormatTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";

    @Test
    void readsAndWritesAnUnlabelledLevel() throws IOException {
        String doc = "<w:document" + NS + "><w:body><w:p><w:pPr><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"1\"/>"
                + "</w:numPr></w:pPr><w:r><w:t>Item</w:t></w:r></w:p></w:body></w:document>";
        String num = "<w:numbering" + NS + "><w:abstractNum w:abstractNumId=\"0\"><w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/>"
                + "<w:numFmt w:val=\"none\"/><w:lvlText w:val=\"\"/></w:lvl></w:abstractNum>"
                + "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num></w:numbering>";
        Document d = DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml", "word/numbering.xml"},
                new String[] {doc, num}));
        Paragraph p = (Paragraph) d.blocks.get(0);
        assertEquals(Paragraph.FORMAT_NONE, p.listFormat);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        Paragraph again = (Paragraph) DocxFormatTest.read(o.toByteArray()).blocks.get(0);
        assertEquals(Paragraph.FORMAT_NONE, again.listFormat);
    }
}
