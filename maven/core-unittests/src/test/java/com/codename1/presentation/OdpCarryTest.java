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

import com.codename1.impl.office.PackagePassthrough;
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// An OpenDocument presentation keeps the custom-shape equations, table replacement pictures and
/// master-page themes it was read with, and drops what an edit made stale.
class OdpCarryTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:drawooo=\"http://openoffice.org/2010/draw\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\""
            + " xmlns:presentation=\"urn:oasis:names:tc:opendocument:xmlns:presentation:1.0\"";

    private static final String CONTENT = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<office:document-content" + NS + "><office:body><office:presentation>"
            + "<draw:page draw:name=\"page1\">"
            + "<draw:custom-shape svg:x=\"1cm\" svg:y=\"1cm\" svg:width=\"5cm\" svg:height=\"5cm\">"
            + "<draw:enhanced-geometry svg:viewBox=\"0 0 21600 21600\" draw:type=\"mso-spt100\""
            + " drawooo:sub-view-size=\"10 10\" draw:enhanced-path=\"M 0 0 L ?f0 21600 Z N\">"
            + "<draw:equation draw:name=\"f0\" draw:formula=\"$0 *2\"/>"
            + "<draw:handle draw:handle-position=\"$0 top\"/></draw:enhanced-geometry>"
            + "</draw:custom-shape>"
            + "<draw:frame svg:x=\"1cm\" svg:y=\"7cm\" svg:width=\"5cm\" svg:height=\"2cm\">"
            + "<table:table><table:table-column/><table:table-row><table:table-cell>"
            + "<text:p>bla</text:p></table:table-cell></table:table-row></table:table>"
            + "<draw:image xlink:href=\"Pictures/TablePreview1.svm\"/></draw:frame>"
            + "</draw:page></office:presentation></office:body></office:document-content>";

    private static byte[] zip(String... nameThenContent) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        for (int i = 0; i < nameThenContent.length; i += 2) {
            z.putNextEntry(new ZipEntry(nameThenContent[i]));
            z.write(nameThenContent[i + 1].getBytes("UTF-8"));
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
                return new String(bo.toByteArray(), "UTF-8");
            }
        }
        return null;
    }

    private static String written(Presentation p) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        p.write(bo, Presentation.Format.ODP);
        return part(bo.toByteArray(), "content.xml");
    }

    private static Presentation read() throws IOException {
        return Presentation.read(new ByteArrayInputStream(zip(
                "mimetype", "application/vnd.oasis.opendocument.presentation",
                "content.xml", CONTENT)), Presentation.Format.ODP);
    }

    @Test
    void keepsEquationsAndPreviewWhileUnedited() throws Exception {
        String c = written(read());
        assertTrue(c.indexOf("draw:formula=\"$0 *2\"") >= 0, c);
        assertTrue(c.indexOf("<draw:handle ") >= 0, c);
        assertTrue(c.indexOf("xmlns:drawooo=") >= 0, c);
        assertTrue(c.indexOf("Pictures/TablePreview1.svm") >= 0, c);
    }

    @Test
    void dropsWhatAnEditMadeStale() throws Exception {
        Presentation p = read();
        Slide s = p.slides.get(0);
        ShapeElement shape = (ShapeElement) s.elements.get(0);
        TableElement table = (TableElement) s.elements.get(1);
        ShapeElement flipped = (ShapeElement) shape.withTransform(shape.x, shape.y, shape.width,
                shape.height, 0, true, false);
        assertNull(flipped.getGeometrySource());
        ShapeElement moved = (ShapeElement) shape.withTransform(shape.x + 5, shape.y, shape.width,
                shape.height, 0, shape.flipH, shape.flipV);
        assertTrue(moved.getGeometrySource() != null);
        assertNull(table.withTable(table.table).getPreview());
        assertEquals("Pictures/TablePreview1.svm",
                ((TableElement) table.withTransform(1, 1, 50, 50, 0, false, false)).getPreview());
        assertNull(OdpReader.carriedGeometry("<draw:enhanced-geometry x:y=\"1\"/>"));
    }

    @Test
    void putsBackMasterTheme() {
        String src = "<style:master-page style:name=\"Default\" a=\"1\"><loext:theme loext:name=\"T\">"
                + "<loext:color loext:name=\"dk1\"/></loext:theme><draw:frame/></style:master-page>";
        String out = "<r xmlns:loext=\"x\"><style:master-page style:name=\"Default\" b=\"2\"/></r>";
        String r = PackagePassthrough.masterThemes(src, out);
        assertTrue(r.indexOf("b=\"2\"><loext:theme loext:name=\"T\">") >= 0, r);
        assertEquals(r, PackagePassthrough.masterThemes(src, r));
        assertFalse(PackagePassthrough.masterThemes(src, "<style:master-page style:name=\"Default\"/>")
                .indexOf("loext") >= 0);
    }

    @Test
    void writesPlainShapesBackAsThemselves() throws Exception {
        String content = CONTENT.replace("<draw:frame svg:x=\"1cm\" svg:y=\"7cm\"",
                "<draw:rect svg:x=\"7cm\" svg:y=\"1cm\" svg:width=\"2cm\" svg:height=\"2cm\"/>"
                + "<draw:ellipse svg:x=\"9cm\" svg:y=\"1cm\" svg:width=\"2cm\" svg:height=\"2cm\">"
                + "<text:p>e</text:p></draw:ellipse><draw:frame svg:x=\"1cm\" svg:y=\"7cm\"");
        Presentation p = Presentation.read(new ByteArrayInputStream(zip(
                "mimetype", "application/vnd.oasis.opendocument.presentation",
                "content.xml", content)), Presentation.Format.ODP);
        String c = written(p);
        assertTrue(c.indexOf("<draw:rect ") >= 0, c);
        assertTrue(c.indexOf("<draw:ellipse ") >= 0 && c.indexOf(">e</") >= 0, c);
        // an edit to another geometry is written from the model
        Slide s = p.slides.get(0);
        ShapeElement rect = null;
        for (SlideElement e : s.elements) {
            if (e instanceof ShapeElement && "rect".equals(((ShapeElement) e).geometry)
                    && ((ShapeElement) e).getGeometrySource() == null) {
                rect = (ShapeElement) e;
            }
        }
        assertTrue(rect != null);
        assertEquals("rect", OdpWriter.plainElement(rect));
        ShapeElement flipped = (ShapeElement) rect.withTransform(rect.x, rect.y, rect.width,
                rect.height, 0, true, false);
        assertNull(OdpWriter.plainElement(flipped));
    }

    @Test
    void putsBackMasterPlaceholderFramesNotDecoration() {
        String src = "<office:master-styles><style:master-page style:name=\"Default\">"
                + "<draw:frame presentation:class=\"footer\" presentation:style-name=\"M1\"><draw:text-box/></draw:frame>"
                + "<draw:custom-shape draw:name=\"deco\"/>"
                + "<presentation:notes><draw:rect draw:style-name=\"M2\"/></presentation:notes>"
                + "</style:master-page></office:master-styles>";
        String out = "<r><s style:name=\"M1\"/><s style:name=\"M2\"/><style:master-page style:name=\"Default\" b=\"2\">"
                + "<presentation:notes style:page-layout-name=\"PM2\"/></style:master-page></r>";
        String r = PackagePassthrough.masterFurniture(src, out);
        assertTrue(r.indexOf("presentation:class=\"footer\"") >= 0, r);
        assertFalse(r.indexOf("deco") >= 0, r);
        assertTrue(r.indexOf("<presentation:notes style:page-layout-name=\"PM2\"><draw:rect") >= 0, r);
        assertEquals(r, PackagePassthrough.masterFurniture(src, r));
        // a frame naming a style the written part lacks stays out
        assertFalse(PackagePassthrough.masterFurniture(src, out.replace("\"M1\"", "\"X\""))
                .indexOf("footer") >= 0);
    }
}
