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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A run's language, a field inside a link, unused list styles, the lists of a tracked
/// deletion and an inline content control survive an ODT pass.
class OdtLanguageAndCarriedMarkupTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\""
            + " xmlns:loext=\"urn:org:documentfoundation:names:experimental:office:xmlns:loext:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\"";

    private static byte[] odt(String auto, String body) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "META-INF/manifest.xml", ("<manifest:manifest xmlns:manifest="
                + "\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\">"
                + "<manifest:file-entry manifest:full-path=\"/\" manifest:media-type="
                + "\"application/vnd.oasis.opendocument.text\"/></manifest:manifest>").getBytes("UTF-8"));
        put(zip, "content.xml", ("<office:document-content" + NS + "><office:automatic-styles>" + auto
                + "</office:automatic-styles><office:body><office:text>" + body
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

    private static byte[] bytes(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return out.toByteArray();
    }

    private static String content(Document d) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(bytes(d, Document.Format.ODT)));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("content.xml".equals(e.getName())) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    o.write(buf, 0, n);
                }
                return new String(o.toByteArray(), "UTF-8");
            }
        }
        throw new IOException("no content.xml");
    }

    private static Document read(byte[] b, Document.Format f) throws IOException {
        return Document.read(new ByteArrayInputStream(b), f);
    }

    private static TextStyle firstStyle(Document d) {
        return ((Paragraph) d.blocks.get(0)).text.styleAt(0);
    }

    @Test
    void languageRoundTripsThroughOdtAndDocx() throws IOException {
        byte[] src = odt("<style:style style:name=\"T1\" style:family=\"text\">"
                + "<style:text-properties fo:language=\"de\" fo:country=\"AT\"/></style:style>",
                "<text:p><text:span text:style-name=\"T1\">Gruss</text:span></text:p>");
        Document d = read(src, Document.Format.ODT);
        assertEquals("de-AT", firstStyle(d).getLanguage());
        String c = content(d);
        assertTrue(c.indexOf("fo:language=\"de\" fo:country=\"AT\"") >= 0, c);
        assertEquals("de-AT", firstStyle(read(bytes(d, Document.Format.ODT), Document.Format.ODT)).getLanguage());
        assertEquals("de-AT", firstStyle(read(bytes(d, Document.Format.DOCX), Document.Format.DOCX)).getLanguage());
        TextStyle s = firstStyle(d);
        // derived copies keep it, and it takes part in equality
        assertEquals("de-AT", s.withBold(true).getLanguage());
        assertNotEquals(s, s.withLanguage("fr-FR"));
        assertEquals(s, s.withLanguage("fr-FR").withLanguage("de-AT"));
    }

    @Test
    void fieldInsideLinkKeepsLink() throws IOException {
        byte[] src = odt("", "<text:p><text:a xlink:type=\"simple\" xlink:href=\"mailto:a@b.c\">"
                + "<text:sender-email/></text:a></text:p>");
        String c = content(read(src, Document.Format.ODT));
        int a = c.indexOf("xlink:href=\"mailto:a@b.c\"");
        assertTrue(a >= 0 && c.indexOf("sender-email", a) > a, c);
    }

    @Test
    void unusedListStyleIsCarriedRenamed() throws IOException {
        byte[] src = odt("<text:list-style style:name=\"L7\"><text:list-level-style-bullet text:level=\"1\""
                + " text:bullet-char=\"*\"><style:text-properties style:font-name=\"StarSymbol\"/>"
                + "</text:list-level-style-bullet></text:list-style>", "<text:p>x</text:p>");
        String c = content(read(src, Document.Format.ODT));
        assertTrue(c.indexOf("style:name=\"cn1o-uL7\"") >= 0, c);
        assertTrue(c.indexOf("style:font-name=\"StarSymbol\"") >= 0, c);
    }

    @Test
    void deletedListKeepsItsStructureWhileUnchanged() throws IOException {
        byte[] src = odt("", "<text:tracked-changes><text:changed-region text:id=\"c1\"><text:deletion>"
                + "<office:change-info><dc:creator>A</dc:creator><dc:date>2020-01-01T00:00:00</dc:date>"
                + "</office:change-info><text:p>one</text:p><text:list><text:list-item><text:p>two</text:p>"
                + "</text:list-item></text:list></text:deletion></text:changed-region></text:tracked-changes>"
                + "<text:p>a<text:change text:change-id=\"c1\"/>b</text:p>");
        Document d = read(src, Document.Format.ODT);
        assertTrue(((Paragraph) d.blocks.get(0)).text.plainText().indexOf("one\ntwo") >= 0);
        String c = content(d);
        assertTrue(c.indexOf("<text:list-item><text:p>two</text:p>") >= 0, c);
    }

    @Test
    void textContentControlRoundTrips() throws IOException {
        byte[] src = odt("", "<text:p><loext:content-control loext:showing-place-holder=\"true\""
                + " loext:alias=\"Name\" loext:tag=\"t1\" loext:id=\"5\"><text:span>Type</text:span>"
                + "</loext:content-control></text:p>");
        Document d = read(src, Document.Format.ODT);
        Object o = ((Paragraph) d.blocks.get(0)).text.objectAt(0);
        assertTrue(o instanceof ContentControl);
        ContentControl cc = (ContentControl) o;
        assertEquals("Name", cc.title);
        assertEquals("t1", cc.tag);
        assertTrue(cc.isShowingPlaceholder());
        String c = content(d);
        assertTrue(c.indexOf("<loext:content-control loext:showing-place-holder=\"true\"") >= 0, c);
        // an edited control is written as the model's own field, never with stale attributes
        assertNull(cc.withProperties("t2", "Name", null).odfStartAttributes());
    }
}
