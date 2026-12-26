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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A linked picture -- an image outside the package, or a drawing read from OpenDocument that
/// Word has no form for -- stays a picture through a Word save, linked with `r:link`.
class DocxLinkedPictureTest extends UITestBase {
    @Test
    void linkedPictureSurvivesAWordSave() throws IOException {
        check(Document.Format.DOCX);
    }

    @Test
    void linkedPictureSurvivesAnOpenDocumentSave() throws IOException {
        check(Document.Format.ODT);
    }

    private static void check(Document.Format format) throws IOException {
        List<Block> blocks = new ArrayList<Block>();
        Picture linked = Picture.linked("i1", "http://example.com/a.png", 120, 60, "remote");
        blocks.add(new Paragraph("p1", RichText.of(linked, TextStyle.DEFAULT)));
        Document d = new Document(blocks, PageSpec.A4, null, 10);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, format);
        Document back = Document.read(new ByteArrayInputStream(out.toByteArray()), format);
        Paragraph p = (Paragraph) back.blocks.get(0);
        Inline o = p.text.runObject(0);
        assertTrue(o instanceof Picture, "the picture is read back");
        Picture read = (Picture) o;
        assertTrue(read.isLinked());
        assertEquals("http://example.com/a.png", read.source);
        assertEquals("remote", read.description);
        assertEquals(120f, read.width, 0.5f);
    }
}
