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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The source's default paragraph style comes back with its real widow control, and a
/// drawing inside a `draw:a` link keeps the link while it is unedited.
class OdtDefaultWidowAndLinkTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\"";

    private static byte[] odt(String styles, String body) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "META-INF/manifest.xml", ("<manifest:manifest xmlns:manifest="
                + "\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\">"
                + "<manifest:file-entry manifest:full-path=\"/\" manifest:media-type="
                + "\"application/vnd.oasis.opendocument.text\"/></manifest:manifest>").getBytes("UTF-8"));
        if (styles != null) {
            put(zip, "styles.xml", ("<office:document-styles" + NS + "><office:styles>" + styles
                    + "</office:styles></office:document-styles>").getBytes("UTF-8"));
        }
        put(zip, "content.xml", ("<office:document-content" + NS + "><office:body><office:text>" + body
                + "</office:text></office:body></office:document-content>").getBytes("UTF-8"));
        zip.finish();
        return out.toByteArray();
    }

    private static void put(com.codename1.io.zip.ZipArchiveOutputStream zip, String name, byte[] b)
            throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(b, 0, b.length);
        zip.closeEntry();
    }

    private static String part(Document d, String name) throws IOException {
        return part(null, d, name);
    }

    /// The part of `d` written as ODT, carried over `src` when that is not null.
    private static String part(byte[] src, Document d, String name) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        byte[] w = out.toByteArray();
        if (src != null) {
            w = com.codename1.impl.office.PackagePassthrough.carry(src, w);
        }
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(w));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (name.equals(e.getName())) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    o.write(buf, 0, n);
                }
                return new String(o.toByteArray(), "UTF-8");
            }
        }
        throw new IOException("no " + name);
    }

    private static String defaultProps(String styles) {
        int s = styles.indexOf("<style:default-style style:family=\"paragraph\">");
        assertTrue(s >= 0, styles);
        return styles.substring(s, styles.indexOf("</style:default-style>", s));
    }

    private static Document read(byte[] b) throws IOException {
        return Document.read(new ByteArrayInputStream(b), Document.Format.ODT);
    }

    @Test
    void sourceDefaultWithWidowControlOffStaysOff() throws IOException {
        byte[] src = odt("<style:default-style style:family=\"paragraph\">"
                + "<style:paragraph-properties fo:widows=\"0\" fo:orphans=\"0\" style:tab-stop-distance=\"1.25cm\">"
                + "<style:tab-stops/></style:paragraph-properties></style:default-style>",
                "<text:p>one</text:p><text:p>two</text:p>");
        Document d = read(src);
        // the model follows the source default, as the DOCX reader does
        assertFalse(((Paragraph) d.blocks.get(0)).widowControl);
        String def = defaultProps(part(src, d, "styles.xml"));
        assertTrue(def.indexOf("fo:widows=\"0\"") >= 0 && def.indexOf("fo:orphans=\"0\"") >= 0, def);
        assertFalse(def.indexOf("fo:widows=\"2\"") >= 0, def);
        // the source's other attributes and children are kept
        assertTrue(def.indexOf("style:tab-stop-distance=\"1.25cm\"") >= 0, def);
        assertTrue(def.indexOf("<style:tab-stops/>") >= 0, def);
    }

    @Test
    void sourceCountIsTheRealValueWhileTheModelAgrees() throws IOException {
        byte[] src = odt("<style:default-style style:family=\"paragraph\">"
                + "<style:paragraph-properties fo:widows=\"3\" fo:orphans=\"4\"/></style:default-style>",
                "<text:p>one</text:p>");
        Document d = read(src);
        assertTrue(((Paragraph) d.blocks.get(0)).widowControl);
        String def = defaultProps(part(src, d, "styles.xml"));
        assertTrue(def.indexOf("fo:widows=\"3\"") >= 0 && def.indexOf("fo:orphans=\"4\"") >= 0, def);
        // the model turns it off everywhere: the writer's value wins over the stale source count
        List<Block> off = new ArrayList<Block>();
        off.add(((Paragraph) d.blocks.get(0)).withWidowControl(false));
        String edited = defaultProps(part(src, d.withBlocks(off), "styles.xml"));
        assertTrue(edited.indexOf("fo:widows=\"0\"") >= 0, edited);
        assertFalse(edited.indexOf("fo:widows=\"3\"") >= 0, edited);
    }

    private static final String LINKED = "<text:p>see <draw:a xlink:type=\"simple\" xlink:href=\"http://example.com/\">"
            + "<draw:frame draw:name=\"F1\" text:anchor-type=\"as-char\" svg:width=\"2cm\" svg:height=\"1cm\">"
            + "<draw:image xlink:href=\"Pictures/missing.png\"/></draw:frame></draw:a> here</text:p>";

    private static Picture picture(Document d) {
        for (int i = 0; i < d.blocks.size(); i++) {
            Block b = d.blocks.get(i);
            if (b instanceof Picture) {
                return (Picture) b;
            }
            if (b instanceof Paragraph) {
                RichText t = ((Paragraph) b).text;
                for (int c = 0; c < t.length(); c++) {
                    if (t.objectAt(c) instanceof Picture) {
                        return (Picture) t.objectAt(c);
                    }
                }
            }
        }
        return null;
    }

    @Test
    void linkAroundADrawingIsKeptWhileUnedited() throws IOException {
        Document d = read(odt(null, LINKED));
        assertNotNull(picture(d));
        String c = part(d, "content.xml");
        assertTrue(c.indexOf("<draw:a xlink:type=\"simple\" xlink:href=\"http://example.com/\">") >= 0, c);
    }

    @Test
    void editedDrawingDropsTheLink() throws IOException {
        Picture pic = picture(read(odt(null, LINKED)));
        assertNotNull(pic);
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", RichText.of(pic.withDescription("edited"), TextStyle.DEFAULT)));
        String c = part(new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false),
                "content.xml");
        assertFalse(c.indexOf("http://example.com/") >= 0, c);
        assertTrue(c.indexOf("edited") >= 0, c);
    }

    @Test
    void columnStylesSurviveWhenTheFileDeclaresMoreColumnsThanTheCellsUse() throws IOException {
        String body = "<table:table><table:table-column table:style-name=\"C1\"/>"
                + "<table:table-column table:style-name=\"C2\"/><table:table-column table:style-name=\"C3\"/>"
                + "<table:table-row><table:table-cell><text:p>a</text:p></table:table-cell>"
                + "<table:table-cell><text:p>b</text:p></table:table-cell></table:table-row></table:table>";
        String content = "<office:automatic-styles>"
                + "<style:style style:family=\"table-column\" style:name=\"C1\"><style:table-column-properties style:rel-column-width=\"7*\"/></style:style>"
                + "<style:style style:family=\"table-column\" style:name=\"C2\"><style:table-column-properties style:rel-column-width=\"9*\"/></style:style>"
                + "<style:style style:family=\"table-column\" style:name=\"C3\"><style:table-column-properties style:rel-column-width=\"5*\"/></style:style>"
                + "</office:automatic-styles><office:body><office:text>";
        String c = part(read(odtWithStyles(content, body)), "content.xml");
        assertTrue(c.indexOf("style:rel-column-width=\"7*\"") >= 0, c);
        assertTrue(c.indexOf("style:rel-column-width=\"9*\"") >= 0, c);
    }

    private static byte[] odtWithStyles(String head, String body) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "content.xml", ("<office:document-content" + NS + ">" + head + body
                + "</office:text></office:body></office:document-content>").getBytes("UTF-8"));
        zip.finish();
        return out.toByteArray();
    }
}
