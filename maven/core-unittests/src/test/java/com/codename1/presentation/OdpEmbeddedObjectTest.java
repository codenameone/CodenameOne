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
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// An embedded object read as its replacement picture is written back with its parts while
/// the picture is kept, and dropped once the picture is replaced.
class OdpEmbeddedObjectTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\"";

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13,
        'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0, 0x1f, 0x15, (byte) 0xc4,
        (byte) 0x89, 0, 0, 0, 13, 'I', 'D', 'A', 'T', 0x78, (byte) 0x9c, 0x63, (byte) 0xf8,
        (byte) 0xff, (byte) 0xff, 0x3f, 0, 5, (byte) 0xfe, 2, (byte) 0xfe, (byte) 0xa7, 0x35,
        (byte) 0x81, (byte) 0x84, 0, 0, 0, 0, 'I', 'E', 'N', 'D', (byte) 0xae, 'B', 0x60, (byte) 0x82};

    private static final String MATH = "<?xml version=\"1.0\"?><math xmlns=\"http://www.w3.org/1998/Math/MathML\">"
            + "<mi>x</mi></math>";

    private static byte[] source() throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        put(z, "mimetype", "application/vnd.oasis.opendocument.presentation".getBytes("UTF-8"));
        put(z, "META-INF/manifest.xml", ("<manifest:manifest xmlns:manifest="
                + "\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\">"
                + "<manifest:file-entry manifest:full-path=\"Object 1/\" manifest:media-type="
                + "\"application/vnd.oasis.opendocument.formula\"/>"
                + "<manifest:file-entry manifest:full-path=\"Object 1/content.xml\" manifest:media-type=\"text/xml\"/>"
                + "</manifest:manifest>").getBytes("UTF-8"));
        put(z, "content.xml", ("<office:document-content" + NS + "><office:body><office:presentation>"
                + "<draw:page draw:name=\"p1\"><draw:frame svg:x=\"1cm\" svg:y=\"1cm\" svg:width=\"4cm\""
                + " svg:height=\"2cm\"><draw:object xlink:href=\"./Object 1\"/>"
                + "<draw:image xlink:href=\"./ObjectReplacements/Object 1\"/></draw:frame></draw:page>"
                + "</office:presentation></office:body></office:document-content>").getBytes("UTF-8"));
        put(z, "Object 1/content.xml", MATH.getBytes("UTF-8"));
        put(z, "Object 1/styles.xml", "<office:document-styles/>".getBytes("UTF-8"));
        put(z, "ObjectReplacements/Object 1", PNG);
        z.close();
        return bo.toByteArray();
    }

    private static void put(ZipOutputStream z, String name, byte[] b) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(b);
        z.closeEntry();
    }

    private static Map<String, byte[]> entries(byte[] zip) throws IOException {
        Map<String, byte[]> m = new HashMap<String, byte[]>();
        ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip));
        for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                b.write(buf, 0, n);
            }
            m.put(e.getName(), b.toByteArray());
        }
        return m;
    }

    private static PictureElement picture(Presentation p) {
        for (SlideElement e : p.slides.get(0).elements) {
            if (e instanceof PictureElement) {
                return (PictureElement) e;
            }
        }
        return null;
    }

    /// An object saved with only a thumbnail and settings, no content.xml (odfdom's
    /// Presentation1_INVALID.odp): the replacement image the frame points at must still be
    /// written, or the frame's verbatim markup names a part the package lacks.
    @Test
    void keepsTheReplacementOfAnObjectWithoutContent() throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        put(z, "mimetype", "application/vnd.oasis.opendocument.presentation".getBytes("UTF-8"));
        put(z, "META-INF/manifest.xml", ("<manifest:manifest xmlns:manifest="
                + "\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\"/>").getBytes("UTF-8"));
        put(z, "content.xml", ("<office:document-content" + NS + "><office:body><office:presentation>"
                + "<draw:page draw:name=\"p1\"><draw:frame svg:x=\"1cm\" svg:y=\"1cm\" svg:width=\"4cm\""
                + " svg:height=\"2cm\"><draw:object xlink:href=\"./Object 13\"/>"
                + "<draw:image xlink:href=\"./ObjectReplacements/Object 13\"/></draw:frame></draw:page>"
                + "</office:presentation></office:body></office:document-content>").getBytes("UTF-8"));
        put(z, "Object 13/settings.xml", "<office:document-settings/>".getBytes("UTF-8"));
        put(z, "ObjectReplacements/Object 13", PNG);
        z.close();
        Presentation p = Presentation.read(new ByteArrayInputStream(bo.toByteArray()), Presentation.Format.ODP);
        PictureElement pe = picture(p);
        assertNotNull(pe);
        assertNotNull(pe.getOdfObject());
        Map<String, byte[]> out = entries(p.toBytes(Presentation.Format.ODP));
        assertArrayEquals(PNG, out.get("ObjectReplacements/Object 13"));
        assertNotNull(out.get("Object 13/settings.xml"));
    }

    @Test
    void keepsTheObjectWithItsPicture() throws Exception {
        Presentation p = Presentation.read(new ByteArrayInputStream(source()), Presentation.Format.ODP);
        PictureElement pe = picture(p);
        assertNotNull(pe);
        assertNotNull(pe.getOdfObject());
        Map<String, byte[]> out = entries(p.toBytes(Presentation.Format.ODP));
        assertArrayEquals(MATH.getBytes("UTF-8"), out.get("Object 1/content.xml"));
        assertNotNull(out.get("Object 1/styles.xml"));
        assertArrayEquals(PNG, out.get("ObjectReplacements/Object 1"));
        String content = new String(out.get("content.xml"), "UTF-8");
        assertTrue(content.indexOf("<draw:object xlink:href=\"./Object 1\"") >= 0, content);
        assertTrue(content.indexOf("xlink:href=\"ObjectReplacements/Object 1\"") >= 0, content);
        String manifest = new String(out.get("META-INF/manifest.xml"), "UTF-8");
        assertTrue(manifest.indexOf("application/vnd.oasis.opendocument.formula") >= 0, manifest);
        // moving the frame keeps the object
        assertNotNull(((PictureElement) pe.withTransform(10, 10, 50, 50, 0, false, false)).getOdfObject());
    }

    @Test
    void dropsTheObjectWhenThePictureIsReplaced() throws Exception {
        Presentation p = Presentation.read(new ByteArrayInputStream(source()), Presentation.Format.ODP);
        PictureElement pe = picture(p);
        PictureElement replaced = new PictureElement(pe.id, pe.name, pe.picture, pe.x, pe.y, pe.width,
                pe.height, 0, false, false, 0, 0, 0, 0, null);
        assertNull(replaced.getOdfObject());
        Presentation q = p.withSlide(0, p.slides.get(0).withElements(
                java.util.Collections.<SlideElement>singletonList(replaced)));
        Map<String, byte[]> out = entries(q.toBytes(Presentation.Format.ODP));
        assertFalse(out.containsKey("Object 1/content.xml"));
        assertFalse(new String(out.get("content.xml"), "UTF-8").indexOf("draw:object") >= 0);
    }

    /// A glTF model's poster sits under `Models/Fallbacks/` and is written back as a
    /// `Pictures/` part: the same bytes under another name are no lost embedded object.
    @Test
    void aModelPosterWrittenUnderAnotherNameIsNotALoss() throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        put(z, "mimetype", "application/vnd.oasis.opendocument.presentation".getBytes("UTF-8"));
        put(z, "META-INF/manifest.xml", ("<manifest:manifest xmlns:manifest="
                + "\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\"/>").getBytes("UTF-8"));
        put(z, "content.xml", ("<office:document-content" + NS + "><office:body><office:presentation>"
                + "<draw:page draw:name=\"p1\"><draw:frame svg:x=\"1cm\" svg:y=\"1cm\" svg:width=\"4cm\""
                + " svg:height=\"2cm\"><draw:plugin xlink:href=\"Models/m/m.json\""
                + " draw:mime-type=\"model/vnd.gltf+json\"><draw:param draw:name=\"Loop\""
                + " draw:value=\"true\"/></draw:plugin>"
                + "<draw:image xlink:href=\"Models/Fallbacks/m.png\"/></draw:frame></draw:page>"
                + "</office:presentation></office:body></office:document-content>").getBytes("UTF-8"));
        put(z, "Models/m/m.json", "{\"buffers\":{}}".getBytes("UTF-8"));
        put(z, "Models/Fallbacks/m.png", PNG);
        z.close();
        byte[] src = bo.toByteArray();
        Presentation p = Presentation.read(new ByteArrayInputStream(src), Presentation.Format.ODP);
        byte[] written = p.toBytes(Presentation.Format.ODP);
        Map<String, byte[]> out = entries(written);
        assertNotNull(out.get("Models/m/m.json"));
        assertFalse(out.containsKey("Models/Fallbacks/m.png"));
        java.util.List<String> lost = com.codename1.impl.office.PackagePassthrough.losses(src, written);
        assertFalse(lost.contains("an embedded object"), lost.toString());
    }
}
