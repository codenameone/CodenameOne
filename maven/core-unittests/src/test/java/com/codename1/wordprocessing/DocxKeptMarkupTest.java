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

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// Markup nothing in the model stands for, which a save of an unedited document repeats.
class DocxKeptMarkupTest extends UITestBase {

    private static String saved(String body) throws IOException {
        Document d = DocxFormatTest.read(DocxWidowControlTest.source(body, ""));
        return DocxWidowControlTest.part(DocxWidowControlTest.save(d, Document.Format.DOCX),
                "word/document.xml");
    }

    @Test
    void sectionFormProtectionIsKept() throws IOException {
        String out = saved("<w:p><w:r><w:t>A</w:t></w:r></w:p><w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>"
                + "<w:formProt w:val=\"0\"/></w:sectPr>");
        assertTrue(out.indexOf("<w:formProt w:val=\"0\"/>") > 0, out);
    }

    @Test
    void underlineOffIsStated() throws IOException {
        String out = saved("<w:p><w:r><w:rPr><w:u w:val=\"none\"/></w:rPr><w:t>A</w:t></w:r></w:p>");
        assertTrue(out.indexOf("<w:u w:val=\"none\"/>") > 0, out);
    }

    @Test
    void fieldEndInLaterParagraphKeepsItsRunMarkup() throws IOException {
        String out = saved("<w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r>"
                + "<w:r><w:instrText> PAGE </w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r>"
                + "<w:r><w:t>Entry</w:t></w:r></w:p>"
                + "<w:p><w:r><w:rPr><w:b/><w:bCs/></w:rPr><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>");
        int end = out.indexOf("w:fldCharType=\"end\"");
        int run = out.lastIndexOf("<w:r>", end);
        assertTrue(end > 0 && out.substring(run, end).indexOf("<w:bCs/>") > 0, out);
    }
}
