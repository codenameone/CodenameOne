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

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/// Small print of the package formats: what XML allows that most files never use, and files
/// that say one thing in two ways.
class OfficePackageDetailsTest {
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
}
