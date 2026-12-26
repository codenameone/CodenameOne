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
package com.codename1.presentation;

import com.codename1.junit.UITestBase;
import com.codename1.ui.geom.GeneralPath;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A freeform (`a:custGeom`) is drawn as its path, not its bounding box, and keeps its path
/// through an edited save.
class PptxCustomGeometryTest extends UITestBase {
    // a triangle whose apex is a guide, with a rounded (arcTo) base corner
    private static final String GEOM = "<a:custGeom><a:avLst/><a:gdLst><a:gd name=\"apex\""
            + " fmla=\"*/ w 1 2\"/></a:gdLst><a:ahLst/><a:cxnLst/><a:rect l=\"0\" t=\"0\" r=\"r\""
            + " b=\"b\"/><a:pathLst><a:path w=\"914400\" h=\"914400\"><a:moveTo><a:pt x=\"0\""
            + " y=\"914400\"/></a:moveTo><a:lnTo><a:pt x=\"apex\" y=\"0\"/></a:lnTo><a:lnTo>"
            + "<a:pt x=\"814400\" y=\"814400\"/></a:lnTo><a:arcTo wR=\"100000\" hR=\"100000\""
            + " stAng=\"0\" swAng=\"5400000\"/><a:close/></a:path></a:pathLst></a:custGeom>";

    private static Map<String, byte[]> unzip(byte[] b) throws Exception {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(b));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                o.write(buf, 0, n);
            }
            m.put(e.getName(), o.toByteArray());
        }
        return m;
    }

    private static byte[] zip(Map<String, byte[]> parts) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(o);
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            z.putNextEntry(new ZipEntry(e.getKey()));
            z.write(e.getValue());
            z.closeEntry();
        }
        z.close();
        return o.toByteArray();
    }

    private static String str(byte[] b) throws Exception {
        return new String(b, "UTF-8");
    }

    private static Presentation deck() throws Exception {
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, new ArrayList<SlideElement>(), null,
                Transition.DEFAULT, null, false));
        Presentation base = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        Map<String, byte[]> parts = unzip(base.toBytes(Presentation.Format.PPTX));
        String s = new String(parts.get("ppt/slides/slide1.xml"), "UTF-8");
        int at = s.indexOf("</p:grpSpPr>") + 12;
        String sp = "<p:sp><p:nvSpPr><p:cNvPr id=\"7\" name=\"Tri\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>"
                + "<p:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"914400\" cy=\"914400\"/></a:xfrm>"
                + GEOM + "<a:solidFill><a:srgbClr val=\"FF0000\"/></a:solidFill></p:spPr></p:sp>";
        parts.put("ppt/slides/slide1.xml", (s.substring(0, at) + sp + s.substring(at))
                .getBytes("UTF-8"));
        return Presentation.read(new ByteArrayInputStream(zip(parts)), Presentation.Format.PPTX);
    }

    private static ShapeElement shape(Presentation p) {
        for (SlideElement e : p.getSlides().get(0).elements) {
            if (e instanceof ShapeElement) {
                return (ShapeElement) e;
            }
        }
        return null;
    }

    private static String saved(Presentation p, SlideElement replacement) throws Exception {
        List<SlideElement> edited = new ArrayList<SlideElement>();
        edited.add(replacement);
        List<Slide> out = new ArrayList<Slide>();
        out.add(new Slide("s", null, Fill.NO_FILL, edited, null, Transition.DEFAULT, null, false));
        Presentation q = new Presentation(p.width, p.height, out, p.theme, "t", 10, null);
        return new String(unzip(q.toBytes(Presentation.Format.PPTX)).get("ppt/slides/slide1.xml"),
                "UTF-8");
    }

    @Test
    void aFreeformIsDrawnAsItsPathNotARectangle() throws Exception {
        ShapeElement s = shape(deck());
        assertNotNull(s);
        assertNotNull(s.getCustomGeometry());
        GeneralPath path = SlideRenderer.outline(s);
        // 72pt square: the top corners lie outside a triangle, its centre inside
        assertFalse(path.contains(2, 2), "top-left corner is outside the triangle");
        assertFalse(path.contains(70, 2), "top-right corner is outside the triangle");
        assertTrue(path.contains(36, 50));
        // the rounded corner: the box corner itself is cut off
        assertFalse(path.contains(71.5f, 71.5f));
    }

    @Test
    void anEditedSlideKeepsTheFreeform() throws Exception {
        Presentation p = deck();
        ShapeElement s = shape(p);
        String moved = saved(p, s.withTransform(s.x + 10, s.y, s.width, s.height, 0, false, false));
        // only moved: the file's own element, guides and all
        assertTrue(moved.indexOf(GEOM) >= 0, moved);
        assertFalse(moved.indexOf("prstGeom prst=\"rect\"") >= 0, moved);
        String flipped = saved(p, s.withTransform(s.x, s.y, s.width, s.height, 0, true, false));
        assertFalse(flipped.indexOf("apex") >= 0, "a changed geometry is written from the model");
        assertTrue(flipped.indexOf("<a:custGeom>") >= 0 && flipped.indexOf("cubicBezTo") > 0, flipped);
        // and what the model wrote reads back as the same outline
        Map<String, byte[]> parts = unzip(p.toBytes(Presentation.Format.PPTX));
        parts.put("ppt/slides/slide1.xml", flipped.getBytes("UTF-8"));
        ShapeElement back = shape(Presentation.read(new ByteArrayInputStream(zip(parts)),
                Presentation.Format.PPTX));
        GeneralPath again = SlideRenderer.outline(back);
        // mirrored now: the apex stays centred, the rounded corner moved to the left
        assertFalse(again.contains(2, 2));
        assertTrue(again.contains(36, 50));
        assertFalse(again.contains(0.5f, 71.5f));
        assertTrue(s.withGeometry("ellipse").getCustomGeometry() == null);
        String odp = new String(unzip(new Presentation(p.width, p.height, p.getSlides(), p.theme,
                "t", 10, null).toBytes(Presentation.Format.ODP)).get("content.xml"), "UTF-8");
        assertTrue(odp.indexOf("draw:enhanced-path=\"M 0 21600 L 10800 0") >= 0, odp);
    }
}
