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
package com.codename1.presentation;

import com.codename1.junit.UITestBase;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.DocumentLayout;
import com.codename1.wordprocessing.LayoutItem;
import com.codename1.wordprocessing.Measurer;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextStyle;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// An ODP picture bullet (`list-level-style-image`) is read into the paragraph's list
/// picture at its stated size, drawn by the layout in place of the bullet character, and
/// written back as a picture list style with its image part.
class OdpPictureBulletTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:presentation=\"urn:oasis:names:tc:opendocument:xmlns:presentation:1.0\"";

    // a 2 x 3 PNG header; only the size is read
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13,
        'I', 'H', 'D', 'R', 0, 0, 0, 2, 0, 0, 0, 3, 8, 6, 0, 0, 0};

    private static final String CONTENT = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<office:document-content" + NS + "><office:automatic-styles>"
            + "<text:list-style style:name=\"LI\">"
            + "<text:list-level-style-image text:level=\"1\" xlink:href=\"Pictures/dot.png\">"
            + "<style:list-level-properties fo:width=\"0.3cm\" fo:height=\"0.2cm\"/>"
            + "</text:list-level-style-image>"
            + "<text:list-level-style-bullet text:level=\"2\" text:bullet-char=\"-\"/>"
            + "</text:list-style></office:automatic-styles><office:body><office:presentation>"
            + "<draw:page draw:name=\"p1\"><draw:frame svg:x=\"1cm\" svg:y=\"1cm\" svg:width=\"10cm\""
            + " svg:height=\"5cm\"><draw:text-box><text:list text:style-name=\"LI\"><text:list-item>"
            + "<text:p>Pictured</text:p><text:list><text:list-item><text:p>Plain</text:p>"
            + "</text:list-item></text:list></text:list-item></text:list></draw:text-box></draw:frame>"
            + "</draw:page></office:presentation></office:body></office:document-content>";

    private static byte[] zip(Object... nameThenContent) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        for (int i = 0; i < nameThenContent.length; i += 2) {
            z.putNextEntry(new ZipEntry((String) nameThenContent[i]));
            Object v = nameThenContent[i + 1];
            z.write(v instanceof byte[] ? (byte[]) v : ((String) v).getBytes("UTF-8"));
            z.closeEntry();
        }
        z.close();
        return bo.toByteArray();
    }

    private static ShapeElement frame(Presentation p) {
        return (ShapeElement) p.slides.get(0).elements.get(0);
    }

    @Test
    void readsLaysOutAndWritesThePictureBullet() throws Exception {
        Presentation p = Presentation.read(new ByteArrayInputStream(zip(
                "mimetype", "application/vnd.oasis.opendocument.presentation",
                "Pictures/dot.png", PNG, "content.xml", CONTENT)), Presentation.Format.ODP);
        ShapeElement f = frame(p);
        Paragraph first = (Paragraph) f.text.blocks.get(0);
        Paragraph second = (Paragraph) f.text.blocks.get(1);
        assertNotNull(first.listPicture);
        assertEquals(0.3f * 72 / 2.54f, first.listPicture.width, 0.05f);
        assertEquals(0.2f * 72 / 2.54f, first.listPicture.height, 0.05f);
        assertEquals(PNG.length, first.listPicture.data().length);
        assertNull(second.listPicture, "level 2 is a character bullet");

        DocumentLayout l = new DocumentLayout(f.text.toDocument(280, 140), new Measurer() {
            @Override
            public float width(String text, TextStyle style) {
                return text.length() * style.size * 0.5f;
            }

            @Override
            public float ascent(TextStyle style) {
                return style.size * 0.8f;
            }

            @Override
            public float descent(TextStyle style) {
                return style.size * 0.2f;
            }
        });
        boolean drawn = false;
        for (int pg = 0; pg < l.getPageCount(); pg++) {
            for (LayoutItem it : l.getPage(pg).getItems()) {
                drawn |= it.kind == LayoutItem.PICTURE && it.picture == first.listPicture;
            }
        }
        assertTrue(drawn, "the bullet is drawn as the picture");

        byte[] out = p.toBytes(Presentation.Format.ODP);
        String content = null;
        boolean part = false;
        ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(out));
        for (ZipEntry e = zin.getNextEntry(); e != null; e = zin.getNextEntry()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n = zin.read(buf); n > 0; n = zin.read(buf)) {
                b.write(buf, 0, n);
            }
            if ("content.xml".equals(e.getName())) {
                content = b.toString("UTF-8");
            } else if (e.getName().startsWith("Pictures/") && b.size() == PNG.length) {
                part = true;
            }
        }
        assertNotNull(content);
        assertTrue(content.contains("list-level-style-image"), content);
        assertTrue(part, "the bullet image is written as a package part");
        Presentation again = Presentation.read(new ByteArrayInputStream(out), Presentation.Format.ODP);
        Block b0 = frame(again).text.blocks.get(0);
        assertNotNull(((Paragraph) b0).listPicture);
        assertEquals(first.listPicture.width, ((Paragraph) b0).listPicture.width, 0.05f);
    }

    @Test
    void keepsAnUneditedPolylineWhole() throws Exception {
        String c = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><office:document-content" + NS
                + "><office:body><office:presentation><draw:page draw:name=\"p1\">"
                + "<draw:polyline svg:x=\"1cm\" svg:y=\"1cm\" svg:width=\"4cm\" svg:height=\"1cm\""
                + " svg:viewBox=\"0 0 4000 1000\" draw:points=\"0,0 4000,1000\"/>"
                + "</draw:page></office:presentation></office:body></office:document-content>";
        Presentation p = Presentation.read(new ByteArrayInputStream(zip(
                "mimetype", "application/vnd.oasis.opendocument.presentation", "content.xml", c)),
                Presentation.Format.ODP);
        assertEquals(1, p.slides.get(0).elements.size());
        byte[] out = p.toBytes(Presentation.Format.ODP);
        ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(out));
        String content = "";
        for (ZipEntry e = zin.getNextEntry(); e != null; e = zin.getNextEntry()) {
            if ("content.xml".equals(e.getName())) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = zin.read(buf); n > 0; n = zin.read(buf)) {
                    b.write(buf, 0, n);
                }
                content = b.toString("UTF-8");
            }
        }
        assertTrue(content.contains("draw:points=\"0,0 4000,1000\""), content);
    }
}
