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

/// Marks and fields the ODT reader once dropped: an RDFa text:meta holding a bookmark, a
/// content control around a reference mark, table of contents marks, a user input field and a
/// database record selection.
class OdtMarksInContainersTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\""
            + " xmlns:number=\"urn:oasis:names:tc:opendocument:xmlns:datastyle:1.0\""
            + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:xhtml=\"http://www.w3.org/1999/xhtml\""
            + " xmlns:loext=\"urn:org:documentfoundation:names:experimental:office:xmlns:loext:1.0\"";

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

    private static void noLoss(byte[] src, byte[] out) throws IOException {
        List<String> lost = PackagePassthrough.losses(src, out);
        assertTrue(lost.isEmpty(), lost.toString());
    }

    @Test
    void rdfaMetaHoldingABookmarkStaysAMeta() throws IOException {
        byte[] src = odt("", "<text:p>Name: <text:meta xhtml:about=\"http://x/T\" xhtml:property=\"vcard:fn\">"
                + "<text:bookmark-start text:name=\"M1\"/>J R R Tolkien</text:meta> and"
                + "<text:bookmark-end text:name=\"M1\"/> more</text:p>");
        byte[] out = write(src);
        String c = content(out);
        assertTrue(c.indexOf("<text:meta xhtml:about=\"http://x/T\" xhtml:property=\"vcard:fn\">J R R Tolkien</text:meta>") >= 0, c);
        assertTrue(c.indexOf("text:name=\"M1\"") >= 0, c);
        noLoss(src, out);
    }

    @Test
    void contentControlAroundAReferenceMarkStaysAControl() throws IOException {
        byte[] src = odt("", "<text:p><loext:content-control loext:plain-text=\"true\" loext:id=\"7\">"
                + "<text:reference-mark-start text:name=\"cc\"/>Controls<text:reference-mark-end text:name=\"cc\"/>"
                + "</loext:content-control> see <text:reference-ref text:reference-format=\"text\""
                + " text:ref-name=\"cc\">Controls</text:reference-ref></text:p>");
        byte[] out = write(src);
        String c = content(out);
        assertTrue(c.indexOf("<loext:content-control") >= 0, c);
        assertTrue(c.indexOf("reference-mark-start text:name=\"cc\"") >= 0, c);
        noLoss(src, out);
    }

    @Test
    void tocMarksKeepTheirElements() throws IOException {
        byte[] src = odt("", "<text:h text:outline-level=\"1\"><text:toc-mark-start text:id=\"I1\" text:outline-level=\"1\"/>"
                + "Shapes<text:toc-mark-end text:id=\"I1\"/></text:h>"
                + "<text:p>Range<text:toc-mark text:string-value=\"range element\" text:outline-level=\"2\"/></text:p>");
        byte[] out = write(src);
        String c = content(out);
        assertTrue(c.indexOf("<text:toc-mark-start text:id=\"I1\" text:outline-level=\"1\">") >= 0, c);
        assertTrue(c.indexOf("<text:toc-mark-end text:id=\"I1\">") >= 0, c);
        assertTrue(c.indexOf("text:string-value=\"range element\"") >= 0, c);
        noLoss(src, out);
    }

    @Test
    void userInputAndRowSelectFieldsKeepTheirElements() throws IOException {
        byte[] src = odt("", "<text:p><text:user-field-input text:name=\"Committee\" text:description=\"\">"
                + "OpenDocument</text:user-field-input> rec <text:database-row-select text:table-name=\"biblio\""
                + " text:condition=\"ooow:TRUE\" text:row-number=\"77\" text:database-name=\"Bibliography\"/></text:p>");
        byte[] out = write(src);
        String c = content(out);
        assertTrue(c.indexOf("<text:user-field-input text:name=\"Committee\"") >= 0, c);
        assertTrue(c.indexOf(">OpenDocument</text:user-field-input>") >= 0, c);
        assertTrue(c.indexOf("<text:database-row-select text:table-name=\"biblio\"") >= 0, c);
        noLoss(src, out);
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
