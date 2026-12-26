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

/// A paragraph holding only a picture, inline or a floating object's anchor, stays a paragraph
/// through an ODT save, as it does through DOCX; it used to come back as a picture block.
class OdtFloatingAnchorParagraphTest extends UITestBase {
    @Test
    void floatingObjectParagraphSurvivesOdt() throws IOException {
        Picture pic = new Picture("i1", new byte[] {1, 2, 3}, "image/png", 40, 40, null)
                .withWrap(Picture.SQUARE, Picture.LEFT, 0, 4);
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", RichText.of("before", TextStyle.DEFAULT)));
        blocks.add(new Paragraph("p2", RichText.of(pic, TextStyle.DEFAULT)));
        Document d = new Document(blocks, PageSpec.A4, "t", 10);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        Document back = Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.ODT);
        assertEquals(2, back.blocks.size());
        assertTrue(back.blocks.get(1) instanceof Paragraph, "anchor paragraph became " + back.blocks.get(1));
    }

    @Test
    void inlinePictureParagraphSurvivesOdt() throws IOException {
        Picture pic = new Picture("i1", new byte[] {1, 2, 3}, "image/png", 40, 40, null);
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", RichText.of(pic, TextStyle.DEFAULT)));
        Document d = new Document(blocks, PageSpec.A4, "t", 10);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        Document back = Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.ODT);
        assertEquals(1, back.blocks.size());
        assertTrue(back.blocks.get(0) instanceof Paragraph, "picture paragraph became " + back.blocks.get(0));
    }
}
