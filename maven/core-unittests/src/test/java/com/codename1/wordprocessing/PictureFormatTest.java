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
import com.codename1.util.Base64;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Picture crop, border, transparency, corrections, grayscale and shadow: through every format
/// that stores them, through layout and through PDF export.
class PictureFormatTest extends UITestBase {
    private static final String PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8"
            + "z8DwHwAFBQIAX8jx0gAAAABJRU5ErkJggg==";

    private static PictureFormat look() {
        return PictureFormat.NONE.withCrop(10, 5, 20, 15).withBorder(0xff0000, 1.5f)
                .withTransparency(30).withCorrections(20, -10).withGrayscale(true)
                .withShadow(true);
    }

    private static Document doc(Picture p) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p0", RichText.of("before", TextStyle.DEFAULT)));
        blocks.add(p);
        return new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false);
    }

    private static Picture picture() throws IOException {
        byte[] png = Base64.decode(PNG.getBytes("US-ASCII"));
        return new Picture("i1", png, "image/png", 120, 80, "alt");
    }

    private static PictureFormat back(Picture p, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc(p).write(out, f);
        Document d = Document.read(new ByteArrayInputStream(out.toByteArray()), f);
        for (int i = 0; i < d.size(); i++) {
            Picture got = find(d.get(i));
            if (got != null) {
                return got.format;
            }
        }
        throw new AssertionError(f + " lost the picture");
    }

    private static Picture find(Block b) {
        if (b instanceof Picture) {
            return (Picture) b;
        }
        if (b instanceof Paragraph) {
            RichText t = ((Paragraph) b).text;
            for (int i = 0; i < t.length(); i++) {
                if (t.objectAt(i) instanceof Picture) {
                    return (Picture) t.objectAt(i);
                }
            }
        }
        return null;
    }

    @Test
    void valuesAreClamped() {
        PictureFormat f = PictureFormat.NONE.withCrop(80, 0, 50, 0).withTransparency(400)
                .withBorder(0x123456, 0.3f);
        assertEquals(80, f.cropLeft);
        assertEquals(10, f.cropRight);
        assertEquals(100, f.transparency);
        assertEquals(0.25f, f.borderWidth, 0.0001f);
        assertTrue(PictureFormat.NONE.withBorder(0xff, 0).borderColor < 0);
        assertEquals(0xff808080, PictureFormat.NONE.withGrayscale(true).recolor(0xff808080));
        assertEquals(0xffffffff, PictureFormat.NONE.withCorrections(100, 0).recolor(0xff102030));
    }

    @Test
    void formatSurvivesEveryFormat() throws IOException {
        Picture inline = picture().withFormat(look());
        Picture floating = inline.withWrap(Picture.SQUARE, Picture.RIGHT, 12, 9);
        Document.Format[] formats = {Document.Format.NATIVE, Document.Format.DOCX,
            Document.Format.ODT};
        for (Document.Format f : formats) {
            assertEquals(look(), back(inline, f), f + " inline");
            assertEquals(look(), back(floating, f), f + " floating");
            assertEquals(PictureFormat.NONE, back(picture(), f), f + " plain");
        }
    }

    @Test
    void formattedPictureLaysOutAndExports() throws IOException {
        Document d = doc(picture().withFormat(look()));
        DocumentLayout layout = new DocumentLayout(d, DocumentLayoutTest.FIXED);
        boolean found = false;
        for (int p = 0; p < layout.getPageCount(); p++) {
            for (LayoutItem it : layout.getPage(p).getItems()) {
                found |= it.picture != null && it.picture.format.shadow;
            }
        }
        assertTrue(found, "laid out picture keeps its format");
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(d, pdf);
        assertTrue(pdf.size() > 100);
    }
}
