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

import com.codename1.impl.office.PackagePassthrough;
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// Master pages no paragraph starts, the standard page when the first paragraph starts another,
/// and a table of contents' source go back with the values the source had.
class OdtMasterPagesIndexTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\"";

    private static byte[] source() throws IOException {
        String content = "<office:document-content" + NS + "><office:automatic-styles>"
                + "<style:style style:name=\"P1\" style:family=\"paragraph\""
                + " style:master-page-name=\"First_20_Page\"/></office:automatic-styles>"
                + "<office:body><office:text><text:p text:style-name=\"P1\">first</text:p>"
                + "<text:table-of-content text:name=\"Toc1\"><text:table-of-content-source"
                + " text:outline-level=\"3\"><text:index-title-template>Contents"
                + "</text:index-title-template></text:table-of-content-source><text:index-body>"
                + "<text:index-title text:name=\"Toc1_Head\"><text:p>Contents</text:p></text:index-title>"
                + "<text:p>Chapter one 1</text:p></text:index-body></text:table-of-content>"
                + "<text:p>after</text:p></office:text></office:body></office:document-content>";
        String styles = "<office:document-styles" + NS + "><office:automatic-styles>"
                + "<style:page-layout style:name=\"Mpm1\"><style:page-layout-properties"
                + " fo:page-width=\"21cm\" fo:page-height=\"29.7cm\"/></style:page-layout>"
                + "<style:page-layout style:name=\"Mpm9\"><style:page-layout-properties"
                + " fo:page-width=\"14.8cm\" fo:page-height=\"21cm\"/></style:page-layout>"
                + "<style:style style:name=\"MP7\" style:family=\"paragraph\"><style:paragraph-properties"
                + " fo:text-align=\"center\"/></style:style></office:automatic-styles><office:master-styles>"
                + "<style:master-page style:name=\"Standard\" style:page-layout-name=\"Mpm1\">"
                + "<style:footer><text:p>STANDARD FOOT</text:p></style:footer></style:master-page>"
                + "<style:master-page style:name=\"First_20_Page\" style:page-layout-name=\"Mpm1\">"
                + "<style:footer><text:p>FIRST FOOT</text:p></style:footer></style:master-page>"
                + "<style:master-page style:name=\"Front\" style:page-layout-name=\"Mpm9\">"
                + "<style:footer><text:p text:style-name=\"MP7\"><text:page-number"
                + " style:num-format=\"i\">iv</text:page-number></text:p></style:footer></style:master-page>"
                + "</office:master-styles></office:document-styles>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "content.xml", content.getBytes("UTF-8"));
        put(zip, "styles.xml", styles.getBytes("UTF-8"));
        put(zip, "META-INF/manifest.xml", ("<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:"
                + "opendocument:xmlns:manifest:1.0\"/>").getBytes("UTF-8"));
        zip.finish();
        return out.toByteArray();
    }

    private static void put(com.codename1.io.zip.ZipArchiveOutputStream zip, String name, byte[] b)
            throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(b, 0, b.length);
        zip.closeEntry();
    }

    private static Map<String, byte[]> unzip(byte[] b) throws IOException {
        Map<String, byte[]> m = new HashMap<String, byte[]>();
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(b));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                o.write(buf, 0, n);
            }
            m.put(e.getName(), o.toByteArray());
        }
        return m;
    }

    private static Document read(byte[] b) throws IOException {
        return Document.read(new ByteArrayInputStream(b), Document.Format.ODT);
    }

    private static byte[] write(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        return out.toByteArray();
    }

    private static String part(byte[] b, String name) throws IOException {
        return new String(unzip(b).get(name), "UTF-8");
    }

    @Test
    void unusedAndStandardMasterPagesComeBackWithTheirFooters() throws IOException {
        byte[] src = source();
        byte[] written = write(read(src));
        String own = part(written, "styles.xml");
        assertTrue(own.indexOf("style:name=\"First_20_Page\"") >= 0, own);
        assertTrue(own.indexOf("FIRST FOOT") >= 0, own);
        assertTrue(part(written, "content.xml").indexOf("style:master-page-name=\"First_20_Page\"") >= 0);
        byte[] carried = PackagePassthrough.carry(src, written);
        String styles = part(carried, "styles.xml");
        assertTrue(styles.indexOf("STANDARD FOOT") >= 0, styles);
        assertTrue(styles.indexOf("<text:page-number style:num-format=\"i\">iv</text:page-number>") >= 0,
                styles);
        assertTrue(styles.indexOf("fo:page-width=\"14.8cm\"") >= 0, styles);
        assertTrue(styles.indexOf("FIRST FOOT") >= 0, styles);
        // read again: the first page is still the one the first paragraph starts
        String again = part(write(read(carried)), "styles.xml");
        assertTrue(again.indexOf("FIRST FOOT") >= 0, again);
    }

    @Test
    void hiddenFirstPageHeaderGoesBackWithItsStyles() throws IOException {
        String styles = "<office:document-styles" + NS + "><office:automatic-styles>"
                + "<style:page-layout style:name=\"Mpm1\"/>"
                + "<style:style style:name=\"MP9\" style:family=\"paragraph\"><style:paragraph-properties"
                + " fo:text-align=\"end\"/></style:style></office:automatic-styles><office:master-styles>"
                + "<style:master-page style:name=\"Standard\" style:page-layout-name=\"Mpm1\">"
                + "<style:header><text:p>SHOWN</text:p></style:header>"
                + "<style:header-first style:display=\"false\"><text:p text:style-name=\"MP9\">DRAFT</text:p>"
                + "</style:header-first><style:footer><text:p>FOOT</text:p></style:footer>"
                + "</style:master-page></office:master-styles></office:document-styles>";
        String content = "<office:document-content" + NS + "><office:body><office:text><text:p>x</text:p>"
                + "</office:text></office:body></office:document-content>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "content.xml", content.getBytes("UTF-8"));
        put(zip, "styles.xml", styles.getBytes("UTF-8"));
        put(zip, "META-INF/manifest.xml", ("<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:"
                + "opendocument:xmlns:manifest:1.0\"/>").getBytes("UTF-8"));
        zip.finish();
        byte[] src = out.toByteArray();
        String carried = part(PackagePassthrough.carry(src, write(read(src))), "styles.xml");
        int first = carried.indexOf("<style:header-first style:display=\"false\">");
        assertTrue(first > carried.indexOf("SHOWN") && first < carried.indexOf("<style:footer"), carried);
        assertTrue(carried.indexOf(">DRAFT<") > first, carried);
        assertTrue(carried.indexOf("fo:text-align=\"end\"") >= 0, carried);
        assertTrue(carried.indexOf("<style:header-first") == carried.lastIndexOf("<style:header-first"),
                carried);
    }

    @Test
    void tableOfContentsKeepsItsSourceAroundTheModelBody() throws IOException {
        Document d = read(source());
        String content = part(write(d), "content.xml");
        assertTrue(content.indexOf("<text:table-of-content text:name=\"Toc1\"><text:table-of-content-source"
                + " text:outline-level=\"3\">") >= 0, content);
        assertTrue(content.indexOf("Chapter one 1") > content.indexOf("<text:index-body>"), content);
        assertTrue(content.indexOf("</text:index-body></text:table-of-content>")
                > content.indexOf("Chapter one 1"), content);
        assertTrue(content.indexOf("after") > content.indexOf("</text:table-of-content>"), content);
        String text = read(write(d)).plainText();
        assertTrue(text.indexOf("Chapter one 1") >= 0 && text.indexOf("Contents") >= 0, text);
    }
}
