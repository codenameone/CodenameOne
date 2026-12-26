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
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// OpenDocument clips: a sound with no poster image is read, drawn and written back with its
/// parameters, and a glTF model keeps its own name so its relative references still resolve.
class OdpMediaTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\""
            + " xmlns:presentation=\"urn:oasis:names:tc:opendocument:xmlns:presentation:1.0\"";

    private static final String CONTENT = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<office:document-content" + NS + "><office:body><office:presentation>"
            + "<draw:page draw:name=\"page1\">"
            + "<draw:frame svg:x=\"1cm\" svg:y=\"1cm\" svg:width=\"5cm\" svg:height=\"5cm\">"
            + "<draw:plugin xlink:href=\"Models/duck/duck.json\" draw:mime-type=\"model/vnd.gltf+json\">"
            + "<draw:param draw:name=\"Zoom\" draw:value=\"100%\"/></draw:plugin>"
            + "<draw:image xlink:href=\"Models/Fallbacks/duck.png\"/></draw:frame>"
            + "<draw:frame svg:x=\"7cm\" svg:y=\"1cm\" svg:width=\"5cm\" svg:height=\"5cm\">"
            + "<draw:plugin xlink:href=\"Media/button-1.wav\" draw:mime-type=\"application/vnd.sun.star.media\">"
            + "<draw:param draw:name=\"Loop\" draw:value=\"false\"/>"
            + "<draw:param draw:name=\"VolumeDB\" draw:value=\"0\"/></draw:plugin></draw:frame>"
            + "</draw:page></office:presentation></office:body></office:document-content>";

    private static byte[] zip(String... nameThenContent) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        for (int i = 0; i < nameThenContent.length; i += 2) {
            z.putNextEntry(new ZipEntry(nameThenContent[i]));
            z.write(nameThenContent[i + 1].getBytes("ISO-8859-1"));
            z.closeEntry();
        }
        z.close();
        return bo.toByteArray();
    }

    private static String part(byte[] pkg, String name) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(pkg));
        ZipEntry e;
        while ((e = z.getNextEntry()) != null) {
            if (name.equals(e.getName())) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = z.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                }
                return new String(bo.toByteArray(), "ISO-8859-1");
            }
        }
        return null;
    }

    private static Presentation read() throws IOException {
        return Presentation.read(new ByteArrayInputStream(zip(
                "mimetype", "application/vnd.oasis.opendocument.presentation",
                "content.xml", CONTENT,
                "Models/duck/duck.json", "{\"buffers\":{\"duck\":{\"uri\":\"duck.bin\"}}}",
                "Models/duck/duck.bin", "BIN",
                "Models/Fallbacks/duck.png", "\211PNG\r\n\032\nduck",
                "Media/button-1.wav", "RIFFwave")), Presentation.Format.ODP);
    }

    private static byte[] write(Presentation p, Presentation.Format f) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        p.write(bo, f);
        return bo.toByteArray();
    }

    @Test
    void readsASoundWithoutAPoster() throws Exception {
        Slide s = read().getSlides().get(0);
        assertEquals(2, s.elements.size());
        PictureElement sound = (PictureElement) s.elements.get(1);
        assertTrue(sound.isMedia());
        assertEquals("RIFFwave", new String(sound.media.data(), "ISO-8859-1"));
    }

    @Test
    void writesTheSoundBackWithItsParametersAndNoPoster() throws Exception {
        byte[] out = write(read(), Presentation.Format.ODP);
        String c = part(out, "content.xml");
        int at = c.indexOf("Media/button-1.wav");
        assertTrue(at >= 0, c);
        String frame = c.substring(c.lastIndexOf("<draw:frame", at), c.indexOf("</draw:frame>", at));
        assertTrue(frame.indexOf("draw:name=\"Loop\" draw:value=\"false\"") >= 0, frame);
        assertTrue(frame.indexOf("draw:name=\"VolumeDB\"") >= 0, frame);
        assertTrue(frame.indexOf("<draw:image") < 0, frame);
        assertEquals("RIFFwave", part(out, "Media/button-1.wav"));
    }

    @Test
    void keepsTheModelNameAndItsRelativeParts() throws Exception {
        byte[] out = write(read(), Presentation.Format.ODP);
        String c = part(out, "content.xml");
        assertTrue(c.indexOf("xlink:href=\"Models/duck/duck.json\"") >= 0, c);
        assertTrue(c.indexOf("draw:name=\"Zoom\" draw:value=\"100%\"") >= 0, c);
        assertNotNull(part(out, "Models/duck/duck.json"));
        assertEquals("BIN", part(out, "Models/duck/duck.bin"));
        assertTrue(part(out, "META-INF/manifest.xml").indexOf("Models/duck/duck.bin") >= 0);
    }

    @Test
    void exportsTheSoundToPptxAsAudio() throws Exception {
        byte[] out = write(read(), Presentation.Format.PPTX);
        String slide = part(out, "ppt/slides/slide1.xml");
        assertTrue(slide.indexOf("<a:audioFile") >= 0, slide);
        assertTrue(part(out, "[Content_Types].xml").indexOf("Extension=\"wav\"") >= 0);
    }
}
