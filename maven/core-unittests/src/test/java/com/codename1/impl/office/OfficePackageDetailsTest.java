/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.impl.office;

import com.codename1.junit.UITestBase;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Small print of the package formats: what XML allows that most files never use, and files
/// that say one thing in two ways.
class OfficePackageDetailsTest extends UITestBase {
    @Test
    void theTitleOfAChartIsNotThatOfItsAxes() throws Exception {
        String t = "<c:title><c:tx><c:rich><a:p><a:r><a:t>";
        String e = "</a:t></a:r></a:p></c:rich></c:tx></c:title>";
        String xml = "<c:chartSpace xmlns:c=\"c\" xmlns:a=\"a\"><c:chart>" + t + "Sales" + e + "<c:plotArea><c:barChart/>"
                + "<c:catAx>" + t + "Year" + e + "</c:catAx><c:valAx>" + t + "Revenue" + e + "</c:valAx></c:plotArea>"
                + "</c:chart></c:chartSpace>";
        assertEquals("Sales", String.valueOf(ChartXml.read(xml.getBytes("UTF-8")).title));
    }

    @Test
    void anAttributeMayHaveSpaceAroundItsEqualsSign() {
        assertEquals("5", OoxmlCrypto.attr("<a spinCount = \"5\" x='6'/>", "spinCount"));
        assertEquals("6", OoxmlCrypto.attr("<a spinCount = \"5\" x\n=\t'6'/>", "x"));
    }

    @Test
    void aReferenceIsReadOnce() throws Exception {
        Method m = OdfCrypto.class.getDeclaredMethod("unxml", String.class);
        m.setAccessible(true);
        assertEquals("a&lt;b", m.invoke(null, "a&amp;lt;b"));
        assertEquals("<\u05d0>'\"", m.invoke(null, "&lt;&#x5D0;&gt;&apos;&#34;"));
        assertEquals("a&b;c&", m.invoke(null, "a&b;c&"));
    }

    @Test
    void markupInACommentIsNoElement() {
        String xml = "<r><!-- <a>no</a> --><x><![CDATA[<a>no</a>]]></x><a>yes<!-- </a> --></a></r>";
        assertEquals("<a>yes<!-- </a> --></a>", RawXml.element(xml, "a"));
    }

    @Test
    void aPartOneReferenceSpellsRightKeepsItsName() throws Exception {
        Map<String, byte[]> parts = new LinkedHashMap<String, byte[]>();
        parts.put("[Content_Types].xml", "<Types><Override PartName=\"/xl/Sheet1.xml\"/></Types>".getBytes("UTF-8"));
        parts.put("xl/Sheet1.xml", new byte[] {1});
        parts.put("xl/_rels/workbook.xml.rels",
                "<Relationships><Relationship Target=\"sheet1.XML\"/></Relationships>".getBytes("UTF-8"));
        assertNotNull(new HashMap<String, byte[]>(ZipParts.canonicalCase(parts)).get("xl/Sheet1.xml"));
    }

    @Test
    void referencesThatAreNoneAreNotReadOverAndOver() throws Exception {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 400000; i++) {
            b.append('&');
        }
        String s = b.append("amp;").toString();
        Method m = OdfCrypto.class.getDeclaredMethod("unxml", String.class);
        m.setAccessible(true);
        long t = System.currentTimeMillis();
        assertEquals(400000, String.valueOf(m.invoke(null, s)).length());
        assertTrue(System.currentTimeMillis() - t < 5000, "took " + (System.currentTimeMillis() - t));
    }

    @Test
    void findingAnElementReadsNoFurtherThanIt() {
        StringBuilder b = new StringBuilder("<r>");
        for (int i = 0; i < 60000; i++) {
            b.append("<font><sz val=\"11\"/><name val=\"Calibri\"/></font>");
        }
        String xml = b.append("</r>").toString();
        long t = System.currentTimeMillis();
        int at = 0;
        int n = 0;
        for (int[] e = RawXml.span(xml, "font", at); e != null; e = RawXml.span(xml, "font", at)) {
            at = e[1];
            n++;
        }
        assertEquals(60000, n);
        assertTrue(System.currentTimeMillis() - t < 4000, "took " + (System.currentTimeMillis() - t));
    }

    @Test
    void anEntryIsTheSizeTheDirectorySays() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(out);
        zip.putNextEntry(new ZipEntry("a.xml"));
        zip.write("hello".getBytes("UTF-8"));
        zip.closeEntry();
        zip.close();
        final byte[] d = out.toByteArray();
        assertEquals(5, ZipParts.readCentral(d, "test", 1000).get("a.xml").length);
        for (int i = 0; i < d.length - 4; i++) {
            if (d[i] == 'P' && d[i + 1] == 'K' && d[i + 2] == 1 && d[i + 3] == 2) {
                d[i + 24] = 99;
            }
        }
        assertThrows(IOException.class, () -> ZipParts.readCentral(d, "test", 1000));
    }

    @Test
    void theEncryptedPartsOfAPackageShareOneLimit() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(out);
        byte[] zeros = new byte[1024 * 1024];
        for (int i = 0; i < 2; i++) {
            zip.putNextEntry(new ZipEntry("p" + i + ".xml"));
            for (int k = 0; k < 24; k++) {
                zip.write(zeros);
            }
            zip.closeEntry();
        }
        zip.putNextEntry(new ZipEntry("META-INF/manifest.xml"));
        zip.write(("<manifest:manifest><manifest:file-entry manifest:full-path=\"/\" manifest:media-type=\"m\"/>"
                + "<manifest:file-entry manifest:full-path=\"p0.xml\" manifest:media-type=\"a\"/>"
                + "<manifest:file-entry manifest:full-path=\"p1.xml\" manifest:media-type=\"a\"/></manifest:manifest>").getBytes("UTF-8"));
        zip.closeEntry();
        zip.close();
        byte[] locked = OdfCrypto.encrypt(out.toByteArray(), "secret", new byte[16], 1000);
        // within the limit they are read, whatever the names in the manifest look like
        assertEquals(24 * 1024 * 1024, ZipParts.read(new ByteArrayInputStream(OdfCrypto.decrypt(locked, "secret")), "test")
                .get("p1.xml").length);
        Map<String, byte[]> twice = new LinkedHashMap<String, byte[]>(ZipParts.read(new ByteArrayInputStream(locked), "test"));
        String manifest = new String(twice.get("META-INF/manifest.xml"), "UTF-8");
        int from = manifest.lastIndexOf("<manifest:file-entry", manifest.indexOf("p1.xml"));
        int to = manifest.indexOf("</manifest:file-entry>", from) + 22;
        StringBuilder more = new StringBuilder(manifest.substring(0, to));
        for (int i = 2; i < 5; i++) {
            twice.put("p" + i + ".xml", twice.get("p1.xml"));
            more.append(manifest.substring(from, to).replace("p1.xml", "p" + i + ".xml"));
        }
        twice.put("META-INF/manifest.xml", more.append(manifest.substring(to)).toString().getBytes("UTF-8"));
        assertThrows(IOException.class, () -> OdfCrypto.decryptParts(twice, new LinkedHashMap<String, ClipSource>(), "secret"));
    }
}
