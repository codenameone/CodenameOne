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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// OpenDocument input, list, user and database fields read as Word fields that keep the
/// element they were read from, and the user field declarations are carried whole.
class OdtInputFieldsTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\"";

    private static final String DECLS = "<text:user-field-decls><text:user-field-decl office:value-type=\"string\""
            + " office:string-value=\"Bob\" text:name=\"Who\"/></text:user-field-decls>";

    private static byte[] source() throws IOException {
        String content = "<office:document-content" + NS + "><office:body><office:text>" + DECLS
                + "<text:p>A <text:text-input text:description=\"Hint\">typed</text:text-input>"
                + " <text:drop-down text:name=\"Pick\"><text:label text:value=\"one\"/>"
                + "<text:label text:value=\"two\" text:current-selected=\"true\"/>two</text:drop-down>"
                + " <text:user-field-get text:name=\"Who\">Bob</text:user-field-get>"
                + " <text:database-name text:database-name=\"Addr\" text:table-name=\"T\">Addr</text:database-name>"
                + "</text:p></office:text></office:body></office:document-content>";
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

    @Test
    void inputListUserAndDatabaseFieldsRoundTrip() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(source()), Document.Format.ODT);
        List<Field> fields = new ArrayList<Field>();
        RichText t = ((Paragraph) d.blocks.get(0)).text;
        for (int i = 0; i < t.length(); i++) {
            if (t.objectAt(i) instanceof Field) {
                fields.add((Field) t.objectAt(i));
            }
        }
        assertEquals(4, fields.size(), fields.toString());
        assertEquals("FORMTEXT", fields.get(0).instruction);
        assertEquals("typed", fields.get(0).result);
        assertTrue(fields.get(0).docxFormData.indexOf("<w:helpText w:type=\"text\" w:val=\"Hint\"/>") >= 0);
        assertEquals("FORMDROPDOWN", fields.get(1).instruction);
        assertEquals("two", fields.get(1).result);
        assertTrue(fields.get(1).docxFormData.indexOf("<w:result w:val=\"1\"/><w:listEntry w:val=\"one\"/>"
                + "<w:listEntry w:val=\"two\"/>") >= 0, fields.get(1).docxFormData);
        assertEquals("DOCVARIABLE Who", fields.get(2).instruction);
        assertEquals("DATABASE", fields.get(3).instruction);
        String c = content(d);
        assertTrue(c.indexOf(DECLS) >= 0, c);
        assertTrue(c.indexOf("<text:text-input text:description=\"Hint\">typed</text:text-input>") >= 0, c);
        assertTrue(c.indexOf("<text:drop-down text:name=\"Pick\"><text:label text:value=\"one\"/>"
                + "<text:label text:value=\"two\" text:current-selected=\"true\"/>two</text:drop-down>") >= 0, c);
        assertTrue(c.indexOf("<text:user-field-get text:name=\"Who\">Bob</text:user-field-get>") >= 0, c);
        assertTrue(c.indexOf("<text:database-name text:database-name=\"Addr\" text:table-name=\"T\">Addr") >= 0, c);
        Document again = Document.read(new ByteArrayInputStream(write(d)), Document.Format.ODT);
        assertEquals(c, content(again));
    }

    @Test
    void anEditedInputFieldDropsItsElement() {
        Field f = new Field("FORMTEXT", "x", false).withOdfElement("text-input", "");
        assertNull(f.withInstruction("PAGE").odfElement);
    }

    private static byte[] write(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        return out.toByteArray();
    }

    private static String content(Document d) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(write(d)));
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
