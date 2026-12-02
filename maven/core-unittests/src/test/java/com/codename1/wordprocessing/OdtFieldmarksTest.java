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
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Field marks (Word form fields LibreOffice keeps), caption numbers and their references and
/// the title of an index read from OpenDocument go back as the file wrote them, and a field
/// mark becomes the Word form field it describes.
class OdtFieldmarksTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:field=\"urn:openoffice:names:experimental:ooo-ms-interop:xmlns:field:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\"";

    private static final String BOX = "<field:fieldmark text:name=\"cb\""
            + " field:type=\"vnd.oasis.opendocument.field.FORMCHECKBOX\">"
            + "<field:param field:name=\"Checkbox_Name\" field:value=\"Tick1\"/>"
            + "<field:param field:name=\"Checkbox_Checked\" field:value=\"true\"/></field:fieldmark>";
    private static final String TEXT_START = "<field:fieldmark-start text:name=\"tx\""
            + " field:type=\"vnd.oasis.opendocument.field.FORMTEXT\">"
            + "<field:param field:name=\"Name\" field:value=\"Text7\"/></field:fieldmark-start>";
    private static final String LIST = "<field:fieldmark text:name=\"dd\""
            + " field:type=\"vnd.oasis.opendocument.field.FORMDROPDOWN\">"
            + "<field:param field:name=\"Dropdown_ListEntry\" field:value=\"a\"/>"
            + "<field:param field:name=\"Dropdown_ListEntry\" field:value=\"b\"/></field:fieldmark>";

    private static byte[] source() throws IOException {
        String content = "<office:document-content" + NS + "><office:body><office:text>"
                + "<text:p>" + BOX + " yes " + TEXT_START + "typed<field:fieldmark-end/> " + LIST + "</text:p>"
                + "<text:p>Figure <text:sequence text:ref-name=\"refIllustration0\" text:name=\"Illustration\""
                + " text:formula=\"ooow:Illustration+1\" style:num-format=\"A\">A</text:sequence></text:p>"
                + "<text:p>see <text:sequence-ref text:reference-format=\"category-and-value\""
                + " text:ref-name=\"refIllustration0\">Figure A</text:sequence-ref></text:p>"
                + "<text:table-of-content text:name=\"Contents1\"><text:table-of-content-source"
                + " text:outline-level=\"2\"/><text:index-body><text:index-title text:name=\"Contents1_Head\">"
                + "<text:p>Contents</text:p></text:index-title><text:p>Entry 1</text:p>"
                + "</text:index-body></text:table-of-content>"
                + "</office:text></office:body></office:document-content>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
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

    private static String part(Document d, Document.Format f, String name) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()));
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

    private static Document read() throws IOException {
        return Document.read(new ByteArrayInputStream(source()), Document.Format.ODT);
    }

    @Test
    void fieldMarksGoBackAsWritten() throws IOException {
        String c = part(read(), Document.Format.ODT, "content.xml");
        assertTrue(c.indexOf(BOX) >= 0, c);
        assertTrue(c.indexOf(TEXT_START) >= 0, c);
        assertTrue(c.indexOf("typed") > c.indexOf(TEXT_START), c);
        assertTrue(c.indexOf("<field:fieldmark-end/>") > c.indexOf("typed"), c);
        assertTrue(c.indexOf(LIST) >= 0, c);
        // a point mark has no end of its own
        assertEquals(c.indexOf("<field:fieldmark-end/>"), c.lastIndexOf("<field:fieldmark-end/>"), c);
    }

    @Test
    void fieldMarksBecomeWordFormFields() throws IOException {
        String w = part(read(), Document.Format.DOCX, "word/document.xml");
        assertTrue(w.indexOf("FORMCHECKBOX") >= 0, w);
        assertTrue(w.indexOf("<w:name w:val=\"Tick1\"/>") >= 0, w);
        assertTrue(w.indexOf("<w:default w:val=\"1\"/>") >= 0, w);
        assertTrue(w.indexOf("FORMTEXT") >= 0 && w.indexOf("<w:textInput/>") >= 0, w);
        assertTrue(w.indexOf("<w:listEntry w:val=\"a\"/><w:listEntry w:val=\"b\"/>") >= 0, w);
        // and back: Word's form fields are field marks again
        Document again = Document.read(new ByteArrayInputStream(bytes(read(), Document.Format.DOCX)),
                Document.Format.DOCX);
        String c = part(again, Document.Format.ODT, "content.xml");
        assertTrue(c.indexOf("field:type=\"vnd.oasis.opendocument.field.FORMCHECKBOX\"") >= 0, c);
        assertTrue(c.indexOf("<field:param field:name=\"Checkbox_Checked\" field:value=\"true\"/>") >= 0, c);
        assertTrue(c.indexOf("field:type=\"vnd.oasis.opendocument.field.FORMTEXT\"") >= 0, c);
    }

    private static byte[] bytes(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return out.toByteArray();
    }

    @Test
    void captionNumbersAndTheirReferencesKeepNameAndFormat() throws IOException {
        String c = part(read(), Document.Format.ODT, "content.xml");
        assertTrue(c.indexOf("text:ref-name=\"refIllustration0\" text:name=\"Illustration\"") >= 0, c);
        assertTrue(c.indexOf("style:num-format=\"A\"") >= 0, c);
        assertTrue(c.indexOf("<text:sequence-ref text:reference-format=\"category-and-value\""
                + " text:ref-name=\"refIllustration0\"") >= 0, c);
    }

    @Test
    void indexTitleIsKeptAroundItsParagraphs() throws IOException {
        String c = part(read(), Document.Format.ODT, "content.xml");
        int title = c.indexOf("<text:index-title text:name=\"Contents1_Head\">");
        assertTrue(title > c.indexOf("<text:index-body>"), c);
        int end = c.indexOf("</text:index-title>");
        assertTrue(c.indexOf("Contents", title) < end && end < c.indexOf("Entry 1"), c);
        assertTrue(c.indexOf("</text:index-body></text:table-of-content>") > c.indexOf("Entry 1"), c);
    }
}
