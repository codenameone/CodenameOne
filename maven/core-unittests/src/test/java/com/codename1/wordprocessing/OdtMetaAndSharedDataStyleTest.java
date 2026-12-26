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
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// In-content metadata keeps the xml:id the RDF names, a date and a time style sharing one
/// name both survive, and the hidden-text, DDE and macro fields keep their elements.
class OdtMetaAndSharedDataStyleTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\""
            + " xmlns:number=\"urn:oasis:names:tc:opendocument:xmlns:datastyle:1.0\""
            + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\"";

    private static byte[] odt(String styles, String body) throws IOException {
        String content = "<office:document-content" + NS + "><office:automatic-styles>" + styles
                + "</office:automatic-styles><office:body><office:text>" + body
                + "</office:text></office:body></office:document-content>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "META-INF/manifest.xml", ("<manifest:manifest xmlns:manifest="
                + "\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\"/>").getBytes("UTF-8"));
        put(zip, "content.xml", content.getBytes("UTF-8"));
        zip.finish();
        return out.toByteArray();
    }

    private static void put(com.codename1.io.zip.ZipArchiveOutputStream zip, String name, byte[] b)
            throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(b, 0, b.length);
        zip.closeEntry();
    }

    @Test
    void metaKeepsItsId() throws IOException {
        String c = content(write(odt("", "<text:p>On <text:meta xml:id=\"id9\">20 March</text:meta>.</text:p>")));
        assertTrue(c.indexOf("<text:meta xml:id=\"id9\">20 March</text:meta>") >= 0, c);
    }

    @Test
    void metaFieldKeepsItsIdAndWhiteSpace() throws IOException {
        String c = content(write(odt("", "<text:p>X <text:meta-field xml:id=\"id7\">(Sign<text:s/>"
                + "</text:meta-field><text:meta xml:id=\"id8\"><text:s text:c=\"2\"/></text:meta>Y</text:p>")));
        assertTrue(c.indexOf("<text:meta-field xml:id=\"id7\">(Sign </text:meta-field>") >= 0, c);
        assertTrue(c.indexOf("<text:meta xml:id=\"id8\"><text:s/><text:s/></text:meta>") >= 0, c);
    }

    @Test
    void annotationRangeLeftEmptyByWhiteSpaceKeepsItsEnd() throws IOException {
        String c = content(write(odt("", "<text:p>X <office:annotation office:name=\"a1\">"
                + "<text:p>note</text:p></office:annotation> <office:annotation-end office:name=\"a1\"/>"
                + "<text:s/>X</text:p>")));
        assertTrue(c.indexOf("<office:annotation-end") >= 0, c);
    }

    @Test
    void rubyKeepsItsStyle() throws IOException {
        String styles = "<style:style style:name=\"Ru1\" style:family=\"ruby\">"
                + "<style:ruby-properties style:ruby-align=\"left\" style:ruby-position=\"below\"/></style:style>";
        String c = content(write(odt(styles, "<text:p><text:ruby text:style-name=\"Ru1\">"
                + "<text:ruby-base>Base</text:ruby-base><text:ruby-text>guide</text:ruby-text></text:ruby></text:p>")));
        assertTrue(c.indexOf("style:ruby-align=\"left\" style:ruby-position=\"below\"") >= 0, c);
        assertTrue(c.indexOf("<text:ruby text:style-name=\"Cn1Ru1\">") >= 0, c);
        assertTrue(c.indexOf("guide") >= 0 && c.indexOf("Base") >= 0, c);
    }

    @Test
    void dateAndTimeStylesSharingANameBothSurvive() throws IOException {
        String styles = "<number:date-style style:name=\"N1\"><number:day/><number:text>.</number:text>"
                + "<number:month/><number:text>.</number:text><number:year/></number:date-style>"
                + "<number:time-style style:name=\"N1\"><number:hours/></number:time-style>";
        String c = content(write(odt(styles, "<text:p><text:date style:data-style-name=\"N1\""
                + " text:date-value=\"2012-09-10\">10.09.12</text:date></text:p>")));
        assertTrue(c.indexOf("<number:date-style") >= 0 && c.indexOf("<number:year") >= 0, c);
        assertTrue(c.indexOf("<number:time-style") >= 0, c);
    }

    @Test
    void hiddenTextDdeAndMacroFieldsKeepTheirElements() throws IOException {
        String c = content(write(odt("", "<text:p><text:hidden-text text:condition=\"ooow:false\""
                + " text:string-value=\"x\">not hidden</text:hidden-text>"
                + "<text:dde-connection text:connection-name=\"s1\">Cell1</text:dde-connection>"
                + "<text:execute-macro text:name=\"m\">Run</text:execute-macro></text:p>")));
        assertTrue(c.indexOf("<text:hidden-text text:condition=\"ooow:false\"") >= 0, c);
        assertTrue(c.indexOf("<text:dde-connection text:connection-name=\"s1\">Cell1") >= 0, c);
        assertTrue(c.indexOf("<text:execute-macro text:name=\"m\">Run") >= 0, c);
    }

    @Test
    void sectionPageCountKeepsItsExtensionElement() throws IOException {
        byte[] src = odt("", "<text:p>Pages: <loext:page-count-range"
                + " xmlns:loext=\"urn:org:documentfoundation:names:experimental:office:xmlns:loext:1.0\""
                + " style:num-format=\"i\">iii</loext:page-count-range></text:p>");
        byte[] out = write(src);
        String c = content(out);
        assertTrue(c.indexOf("<loext:page-count-range style:num-format=\"i\">iii</loext:page-count-range>") >= 0, c);
        List<String> lost = PackagePassthrough.losses(src, out);
        assertTrue(lost.isEmpty(), lost.toString());
    }

    @Test
    void emptyCellPropertiesAreNoLoss() throws IOException {
        byte[] src = odt("<style:style style:name=\"c\" style:family=\"table-cell\">"
                + "<style:table-cell-properties fo:background-color=\"\"/></style:style>",
                "<table:table><table:table-column/><table:table-row>"
                + "<table:table-cell table:style-name=\"c\"><text:p>x</text:p></table:table-cell>"
                + "</table:table-row></table:table>");
        List<String> lost = PackagePassthrough.losses(src, write(src));
        assertTrue(lost.isEmpty(), lost.toString());
    }

    private static byte[] write(byte[] src) throws IOException {
        Document d = Document.read(new ByteArrayInputStream(src), Document.Format.ODT);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        return out.toByteArray();
    }

    private static String content(byte[] odt) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(odt));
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
}
