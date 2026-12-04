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

/// OpenDocument-only fields, index ranges and empty links read as live fields carrying the
/// element and attributes they were read from, and fall back to the model once edited.
class OdtKeptFieldElementsTest extends UITestBase {
    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\"";

    private static byte[] source() throws IOException {
        String content = "<office:document-content" + NS + "><office:body><office:text>"
                + "<text:p>A <text:placeholder text:placeholder-type=\"text\" text:description=\"Hint\">"
                + "&lt;Name&gt;</text:placeholder> <text:sender-company>Acme</text:sender-company>"
                + " <text:chapter text:display=\"name\" text:outline-level=\"1\">Intro</text:chapter>"
                + " <text:initial-creator>Ann</text:initial-creator>"
                + " <text:conditional-text text:condition=\"ooow:1==1\" text:string-value-if-true=\"yes\""
                + " text:string-value-if-false=\"no\" text:current-value=\"true\">yes</text:conditional-text>"
                + " <text:alphabetical-index-mark-start text:id=\"M1\"/>apple"
                + "<text:alphabetical-index-mark-end text:id=\"M1\"/>"
                + "<text:a xlink:type=\"simple\" xlink:href=\"http://x.org/\"/></text:p>"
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

    @Test
    void odfOnlyFieldsKeepTheirElements() throws IOException {
        Document d = Document.read(new ByteArrayInputStream(source()), Document.Format.ODT);
        String c = content(d);
        assertTrue(c.indexOf("<text:placeholder text:placeholder-type=\"text\" text:description=\"Hint\">"
                + "&lt;Name&gt;</text:placeholder>") >= 0, c);
        assertTrue(c.indexOf("<text:sender-company>Acme</text:sender-company>") >= 0, c);
        assertTrue(c.indexOf("<text:chapter text:display=\"name\" text:outline-level=\"1\">Intro") >= 0, c);
        assertTrue(c.indexOf("<text:initial-creator>Ann</text:initial-creator>") >= 0, c);
        assertTrue(c.indexOf("<text:conditional-text text:condition=\"ooow:1==1\"") >= 0, c);
        assertTrue(c.indexOf("<text:alphabetical-index-mark-start text:id=\"M1\">") >= 0, c);
        assertTrue(c.indexOf("<text:alphabetical-index-mark-end text:id=\"M1\">") >= 0, c);
        assertTrue(c.indexOf("<text:a xlink:type=\"simple\" xlink:href=\"http://x.org/\">") >= 0, c);
        // the index range's entry is the text it spans, as a Word XE field
        List<String> instructions = new ArrayList<String>();
        RichText t = ((Paragraph) d.blocks.get(0)).text;
        for (int i = 0; i < t.length(); i++) {
            if (t.objectAt(i) instanceof Field) {
                instructions.add(((Field) t.objectAt(i)).instruction);
            }
        }
        assertTrue(instructions.contains("XE \"apple\""), instructions.toString());
        assertTrue(instructions.contains("HYPERLINK \"http://x.org/\""), instructions.toString());
        assertTrue(instructions.contains("USERADDRESS"), instructions.toString());
        Document again = Document.read(new ByteArrayInputStream(write(d)), Document.Format.ODT);
        assertEquals(c, content(again));
    }

    @Test
    void aMacroFieldKeepsItsBinding() throws IOException {
        String listeners = "<office:event-listeners><script:event-listener script:language=\"ooo:script\""
                + " script:event-name=\"dom:click\" xlink:href=\"vnd.sun.star.script:Standard.Module1.Main"
                + "?language=Basic&amp;location=document\" xlink:type=\"simple\"/></office:event-listeners>";
        String content = "<office:document-content" + NS
                + " xmlns:script=\"urn:oasis:names:tc:opendocument:xmlns:script:1.0\"><office:body><office:text>"
                + "<text:p><text:execute-macro>" + listeners + "Run it</text:execute-macro></text:p>"
                + "</office:text></office:body></office:document-content>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        put(zip, "mimetype", "application/vnd.oasis.opendocument.text".getBytes("UTF-8"));
        put(zip, "content.xml", content.getBytes("UTF-8"));
        zip.finish();
        Document d = Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.ODT);
        String c = content(d);
        // the binding is carried as markup, the result stays the text shown; nothing runs
        assertTrue(c.indexOf("<text:execute-macro>" + listeners + "Run it</text:execute-macro>") >= 0, c);
        assertTrue(c.indexOf("xmlns:script=") >= 0, c);
        assertEquals(c, content(Document.read(new ByteArrayInputStream(write(d)), Document.Format.ODT)));
        // a field given a new instruction is written from the model, without the binding
        Field f = new Field("MACROBUTTON Main Run it", "Run it", false)
                .withOdfElement("execute-macro", "", listeners);
        assertNull(f.withInstruction("MACROBUTTON Other Go").odfContent);
    }

    @Test
    void anEditedFieldFallsBackToTheModel() throws IOException {
        Field f = new Field("XE \"apple\"", "", false)
                .withOdfElement("alphabetical-index-mark-start", " text:id=\"M1\"");
        Field end = new Field("", "", false).withOdfElement("alphabetical-index-mark-end", " text:id=\"M1\"");
        assertNull(f.withInstruction("XE \"pear\"").odfElement);
        RichText.Builder b = new RichText.Builder();
        b.append(f.withInstruction("XE \"pear\""), TextStyle.DEFAULT).append("pear", TextStyle.DEFAULT)
                .append(end, TextStyle.DEFAULT);
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p", b.build()));
        String c = content(new Document(blocks, PageSpec.A4, "Marks", 100));
        assertTrue(c.indexOf("text:string-value=\"pear\"") >= 0, c);
        // the end of a range whose start was edited away is not written alone
        assertTrue(c.indexOf("alphabetical-index-mark-end") < 0, c);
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
