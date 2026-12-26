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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Header and footer parts the source carries but no section names -- related and unused,
/// or reached by nothing -- go back on save exactly as they were read.
class DocxOrphanHeaderTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
    private static final String WML = "application/vnd.openxmlformats-officedocument.wordprocessingml.";
    private static final String USED = "<w:hdr" + NS + "><w:p><w:r><w:t>Used</w:t></w:r></w:p></w:hdr>";
    private static final String UNUSED = "<w:hdr" + NS + "><w:p><w:r><w:t>Unused</w:t></w:r></w:p></w:hdr>";
    private static final String LOOSE = "<w:ftr" + NS + "><w:p><w:r><w:t>Loose</w:t></w:r></w:p></w:ftr>";

    @Test
    void keepsUnusedAndUnrelatedHeaderParts() throws IOException {
        String ct = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/word/document.xml\" ContentType=\"" + WML + "document.main+xml\"/>"
                + "<Override PartName=\"/word/header1.xml\" ContentType=\"" + WML + "header+xml\"/>"
                + "<Override PartName=\"/word/header2.xml\" ContentType=\"" + WML + "header+xml\"/>"
                + "<Override PartName=\"/word/footer9.xml\" ContentType=\"" + WML + "footer+xml\"/></Types>";
        String root = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"" + REL + "officeDocument\" Target=\"word/document.xml\"/>"
                + "</Relationships>";
        String body = "<w:document" + NS + "><w:body><w:p><w:r><w:t>Body</w:t></w:r></w:p><w:sectPr>"
                + "<w:headerReference w:type=\"default\" r:id=\"rId2\"/></w:sectPr></w:body></w:document>";
        String rels = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId2\" Type=\"" + REL + "header\" Target=\"header1.xml\"/>"
                + "<Relationship Id=\"rId3\" Type=\"" + REL + "header\" Target=\"header2.xml\"/>"
                + "</Relationships>";
        byte[] source = DocxFormatTest.zip(new String[] {"[Content_Types].xml",
                "_rels/.rels", "word/document.xml", "word/_rels/document.xml.rels", "word/header1.xml",
                "word/header2.xml", "word/footer9.xml"},
                new String[] {ct, root, body, rels, USED, UNUSED, LOOSE});
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        DocxFormatTest.read(source).write(o, Document.Format.DOCX);
        byte[] saved = PackagePassthrough.carry(source, o.toByteArray());
        Map<String, String> parts = new HashMap<String, String>();
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(saved));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                b.write(buf, 0, n);
            }
            parts.put(e.getName(), new String(b.toByteArray(), "UTF-8"));
        }
        int unused = 0;
        int loose = 0;
        for (Map.Entry<String, String> e : parts.entrySet()) {
            String name = e.getKey().substring(e.getKey().lastIndexOf('/') + 1);
            if (UNUSED.equals(e.getValue()) || LOOSE.equals(e.getValue())) {
                assertTrue(parts.get("word/_rels/document.xml.rels").indexOf(name + "\"") >= 0,
                        "a typed header part stays related");
                if (UNUSED.equals(e.getValue())) {
                    unused++;
                } else {
                    loose++;
                }
            }
        }
        assertEquals(1, unused, parts.keySet().toString());
        assertEquals(1, loose, parts.keySet().toString());
        String doc = parts.get("word/document.xml");
        assertNotNull(doc);
        assertEquals(1, count(doc, "<w:headerReference"), doc);
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }
}
