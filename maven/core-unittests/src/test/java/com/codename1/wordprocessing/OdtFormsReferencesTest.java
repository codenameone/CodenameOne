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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Form controls, point bookmarks, reference marks and their references, and comment bodies
/// read from OpenDocument go back as the file wrote them; an edited comment falls back to the
/// model.
class OdtFormsReferencesTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:form=\"urn:oasis:names:tc:opendocument:xmlns:form:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\""
            + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\"";

    private static byte[] source() throws IOException {
        String content = "<office:document-content" + NS + "><office:automatic-styles>"
                + "<style:style style:name=\"gr1\" style:family=\"graphic\">"
                + "<style:graphic-properties style:wrap=\"none\" fo:border=\"none\"/></style:style>"
                + "<style:style style:name=\"P9\" style:family=\"paragraph\">"
                + "<style:paragraph-properties><style:tab-stops/></style:paragraph-properties></style:style>"
                + "</office:automatic-styles><office:body><office:text>"
                + "<office:forms form:automatic-focus=\"false\">"
                + "<form:form form:name=\"Form\"><form:checkbox form:id=\"control1\""
                + " form:name=\"Check\" form:label=\"Tick\" form:current-state=\"checked\"/>"
                + "</form:form></office:forms>"
                + "<text:p>A <draw:control draw:style-name=\"gr1\" text:anchor-type=\"as-char\""
                + " svg:width=\"2cm\" svg:height=\"0.5cm\" draw:control=\"control1\"/> box</text:p>"
                + "<text:p><text:bookmark text:name=\"here\"/>point"
                + "<office:annotation office:name=\"n1\"><dc:creator>Ann</dc:creator>"
                + "<text:p text:style-name=\"P9\"><text:a xlink:type=\"simple\" xlink:href=\"http://x.org/\">"
                + "http://x.org/</text:a></text:p></office:annotation></text:p>"
                + "<text:p><text:reference-mark-start text:name=\"fig\"/>Figure"
                + "<text:reference-mark-end text:name=\"fig\"/></text:p>"
                + "<text:p>see <text:reference-ref text:reference-format=\"chapter\" text:ref-name=\"fig\">"
                + "1</text:reference-ref> and <text:reference-ref text:reference-format=\"text\""
                + " text:ref-name=\"gone\">x</text:reference-ref></text:p>"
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

    private static String content(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()));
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

    @Test
    void formsAndControlsAreCarried() throws IOException {
        String c = content(Document.read(new ByteArrayInputStream(source()), Document.Format.ODT));
        assertTrue(c.indexOf("<office:text><office:forms form:automatic-focus=\"false\">") >= 0, c);
        assertTrue(c.indexOf("form:current-state=\"checked\"") >= 0, c);
        assertTrue(c.indexOf("<draw:control draw:style-name=\"cn1o-gr1\"") >= 0, c);
        assertTrue(c.indexOf("draw:control=\"control1\"") >= 0, c);
        assertTrue(c.indexOf("style:name=\"cn1o-gr1\"") >= 0, c);
    }

    @Test
    void bookmarksAndReferenceMarksKeepTheirKind() throws IOException {
        String c = content(Document.read(new ByteArrayInputStream(source()), Document.Format.ODT));
        assertTrue(c.indexOf("<text:bookmark text:name=\"here\"/>") >= 0, c);
        assertFalse(c.indexOf("<text:bookmark-end text:name=\"here\"/>") >= 0, c);
        assertTrue(c.indexOf("<text:reference-mark-start text:name=\"fig\"/>") >= 0, c);
        assertTrue(c.indexOf("<text:reference-mark-end text:name=\"fig\"/>") >= 0, c);
        assertTrue(c.indexOf("<text:reference-ref text:reference-format=\"chapter\" text:ref-name=\"fig\"") >= 0, c);
        assertTrue(c.indexOf("<text:reference-ref text:reference-format=\"text\" text:ref-name=\"gone\"") >= 0, c);
        assertEquals("REF fig", OdtReader.referenceInstruction("fig", "chapter"));
        assertEquals("PAGEREF \"a b\"", OdtReader.referenceInstruction("a b", "page"));
    }

    @Test
    void commentBodyIsKeptUntilEdited() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(source()), Document.Format.ODT);
        String c = content(d);
        assertTrue(c.indexOf("<text:a xlink:type=\"simple\" xlink:href=\"http://x.org/\">http://x.org/</text:a>") >= 0, c);
        assertTrue(c.indexOf("<style:tab-stops/>") >= 0, c);
        List<Comment> edited = new ArrayList<Comment>();
        for (Comment m : d.comments) {
            edited.add(new Comment(m.id, m.author, m.date, "changed", m.resolved, m.startId,
                    m.start, m.endId, m.end, m.parentId));
        }
        String e = content(d.withComments(edited));
        assertTrue(e.indexOf("<text:p>changed</text:p>") >= 0, e);
        assertFalse(e.indexOf("http://x.org/</text:a>") >= 0, e);
    }
}
