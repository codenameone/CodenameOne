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
import com.codename1.wordprocessing.Paragraph;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A page's forms and controls, a notes page's forms, list headers and an empty tab stop
/// list survive an OpenDocument presentation round trip; a control whose shape is removed
/// leaves the forms block and its shape stays a plain one.
class OdpFormsTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:form=\"urn:oasis:names:tc:opendocument:xmlns:form:1.0\""
            + " xmlns:presentation=\"urn:oasis:names:tc:opendocument:xmlns:presentation:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\"";

    private static Presentation deck() throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        put(z, "mimetype", "application/vnd.oasis.opendocument.presentation");
        put(z, "content.xml", "<office:document-content" + NS + "><office:automatic-styles>"
                + "<style:style style:name=\"P1\" style:family=\"paragraph\"><style:paragraph-properties>"
                + "<style:tab-stops/></style:paragraph-properties></style:style>"
                + "<text:list-style style:name=\"L1\"><text:list-level-style-bullet text:level=\"1\""
                + " text:bullet-char=\"*\"/></text:list-style></office:automatic-styles>"
                + "<office:body><office:presentation><draw:page draw:name=\"p1\">"
                + "<office:forms><form:form form:name=\"Standard\"><form:properties>"
                + "<form:property form:property-name=\"MaxRows\"/></form:properties>"
                + "<form:button form:id=\"c1\" form:name=\"One\"/>"
                + "<form:button form:id=\"c2\" form:name=\"Two\"/></form:form></office:forms>"
                + "<draw:control draw:control=\"c1\" svg:x=\"1cm\" svg:y=\"1cm\" svg:width=\"2cm\" svg:height=\"1cm\"/>"
                + "<draw:control draw:control=\"c2\" svg:x=\"4cm\" svg:y=\"1cm\" svg:width=\"2cm\" svg:height=\"1cm\"/>"
                + "<draw:frame svg:x=\"1cm\" svg:y=\"4cm\" svg:width=\"8cm\" svg:height=\"4cm\"><draw:text-box>"
                + "<text:list text:style-name=\"L1\"><text:list-header><text:p>Head</text:p></text:list-header>"
                + "<text:list-item><text:p text:style-name=\"P1\">Item</text:p></text:list-item></text:list>"
                + "</draw:text-box></draw:frame>"
                + "<presentation:notes><office:forms><form:form form:name=\"N\"/></office:forms>"
                + "<draw:frame presentation:class=\"notes\"><draw:text-box><text:p>Note</text:p>"
                + "</draw:text-box></draw:frame></presentation:notes>"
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
    void unchangedPageKeepsFormsHeaderAndClearedTabs() throws Exception {
        String c = content(deck());
        assertTrue(c.indexOf("<office:forms>") >= 0, c);
        assertTrue(c.indexOf("form:id=\"c1\"") >= 0 && c.indexOf("form:id=\"c2\"") >= 0, c);
        assertTrue(c.indexOf("draw:control=\"c1\"") >= 0 && c.indexOf("draw:control=\"c2\"") >= 0, c);
        assertTrue(c.indexOf("form:property-name=\"MaxRows\"") >= 0, c);
        assertTrue(c.indexOf("form:name=\"N\"") >= 0, c);
        assertTrue(c.indexOf("<text:list-header>") >= 0, c);
        assertTrue(c.indexOf("<style:tab-stops/>") >= 0, c);
        assertTrue(c.indexOf("xmlns:form=") >= 0, c);
    }

    @Test
    void removedControlLeavesTheFormsBlock() throws Exception {
        Presentation d = deck();
        Slide s = d.getSlides().get(0);
        List<SlideElement> keep = new ArrayList<SlideElement>();
        for (SlideElement e : s.elements) {
            if (!(e instanceof KeptMarkupElement)
                    || ((KeptMarkupElement) e).getMarkup().indexOf("\"c2\"") < 0) {
                keep.add(e);
            }
        }
        assertEquals(s.elements.size() - 1, keep.size());
        String c = content(d.withSlide(0, s.withElements(keep)));
        assertTrue(c.indexOf("form:id=\"c1\"") >= 0, c);
        assertFalse(c.indexOf("form:id=\"c2\"") >= 0, c);
        assertFalse(c.indexOf("draw:control=\"c2\"") >= 0, c);
    }

    @Test
    void headerAndClearedTabsAreInTheModel() throws Exception {
        Slide s = deck().getSlides().get(0);
        boolean header = false;
        boolean cleared = false;
        for (SlideElement e : s.elements) {
            if (e instanceof ShapeElement && ((ShapeElement) e).text != null) {
                for (Object b : ((ShapeElement) e).text.blocks) {
                    if (b instanceof Paragraph) {
                        header |= ((Paragraph) b).isListHeader();
                        cleared |= ((Paragraph) b).isClearedTabStops();
                    }
                }
            }
        }
        assertTrue(header);
        assertTrue(cleared);
        Paragraph p = new Paragraph("x", null).withClearedTabStops(true);
        assertTrue(p.isClearedTabStops());
        assertFalse(p.withListHeader(false).isListHeader());
    }
}
