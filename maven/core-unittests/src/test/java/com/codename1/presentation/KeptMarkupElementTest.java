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
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A 3D scene and a glued connector are kept as their ODF markup with the automatic styles
/// they name, moved by their position attributes, and a connector whose glue target is
/// gone is written as its line.
class KeptMarkupElementTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:dr3d=\"urn:oasis:names:tc:opendocument:xmlns:dr3d:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\"";

    private static final String SCENE = "<dr3d:scene draw:style-name=\"gr1\" svg:x=\"1cm\" svg:y=\"1cm\""
            + " svg:width=\"4cm\" svg:height=\"4cm\" dr3d:projection=\"perspective\">"
            + "<dr3d:light dr3d:diffuse-color=\"#666666\" dr3d:direction=\"(0 0 1)\"/>"
            + "<dr3d:cube draw:style-name=\"gr2\" dr3d:min-edge=\"(-1 -1 -1)\" dr3d:max-edge=\"(1 1 1)\"/>"
            + "</dr3d:scene>";

    private static Presentation deck() throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        put(z, "mimetype", "application/vnd.oasis.opendocument.presentation");
        put(z, "content.xml", "<office:document-content" + NS + "><office:automatic-styles>"
                + "<style:style style:name=\"gr1\" style:family=\"graphic\"><style:graphic-properties"
                + " draw:fill=\"none\"/></style:style><style:style style:name=\"gr2\" style:family=\"graphic\""
                + " style:parent-style-name=\"gr1\"/></office:automatic-styles>"
                + "<office:body><office:presentation><draw:page draw:name=\"p1\">" + SCENE
                + "<draw:rect draw:id=\"a\" svg:x=\"6cm\" svg:y=\"1cm\" svg:width=\"2cm\" svg:height=\"2cm\"/>"
                + "<draw:rect draw:id=\"b\" svg:x=\"10cm\" svg:y=\"1cm\" svg:width=\"2cm\" svg:height=\"2cm\"/>"
                + "<draw:connector draw:start-shape=\"a\" draw:end-shape=\"b\" svg:x1=\"8cm\" svg:y1=\"2cm\""
                + " svg:x2=\"10cm\" svg:y2=\"2cm\"/>"
                + "</draw:page></office:presentation></office:body></office:document-content>");
        z.close();
        return Presentation.read(new ByteArrayInputStream(bo.toByteArray()), Presentation.Format.ODP);
    }

    private static void put(ZipOutputStream z, String name, String s) throws Exception {
        z.putNextEntry(new ZipEntry(name));
        z.write(s.getBytes("UTF-8"));
        z.closeEntry();
    }

    private static String content(Presentation p) throws Exception {
        ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(p.toBytes(Presentation.Format.ODP)));
        for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
            if ("content.xml".equals(e.getName())) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        return null;
    }

    @Test
    void keepsSceneAndConnectorAsRead() throws Exception {
        Presentation p = deck();
        List<SlideElement> els = p.slides.get(0).elements;
        assertEquals(4, els.size());
        assertTrue(els.get(0) instanceof KeptMarkupElement);
        assertTrue(els.get(3) instanceof KeptMarkupElement);
        assertEquals("a", ((KeptMarkupElement) els.get(3)).getStartShape());
        String c = content(p);
        assertNotNull(c);
        assertTrue(c.indexOf("<dr3d:cube draw:style-name=\"cn1kgr2\"") >= 0, c);
        assertTrue(c.indexOf("<style:style style:name=\"cn1kgr1\"") >= 0, c);
        assertTrue(c.indexOf("style:name=\"cn1kgr2\" style:family=\"graphic\" style:parent-style-name=\"cn1kgr1\"") >= 0, c);
        assertTrue(c.indexOf("<draw:connector draw:start-shape=\"a\" draw:end-shape=\"b\"") >= 0, c);
        // and reads back the same
        Presentation again = Presentation.read(new ByteArrayInputStream(p.toBytes(Presentation.Format.ODP)),
                Presentation.Format.ODP);
        assertTrue(again.slides.get(0).elements.get(0) instanceof KeptMarkupElement);
    }

    @Test
    void movesByPositionAndDropsWhenResized() throws Exception {
        KeptMarkupElement k = (KeptMarkupElement) deck().slides.get(0).elements.get(0);
        SlideElement moved = k.withTransform(k.x + 10, k.y, k.width, k.height, 0, false, false);
        assertTrue(moved instanceof KeptMarkupElement);
        String m = ((KeptMarkupElement) moved).getMarkup();
        assertTrue(m.indexOf("svg:y=\"1cm\"") >= 0 && m.indexOf("svg:x=\"1cm\"") < 0, m);
        assertTrue(m.indexOf("<dr3d:cube") >= 0, m);
        assertFalse(k.withTransform(k.x, k.y, k.width * 2, k.height, 0, false, false) instanceof KeptMarkupElement);
    }

    @Test
    void connectorWithoutItsTargetIsALine() throws Exception {
        Presentation p = deck();
        Slide s = p.slides.get(0);
        List<SlideElement> els = new ArrayList<SlideElement>(s.elements);
        els.remove(2);
        p = p.withSlide(0, s.withElements(els));
        String c = content(p);
        assertTrue(c.indexOf("draw:connector") < 0, c);
        assertTrue(c.indexOf("<draw:line") >= 0, c);
    }
}
