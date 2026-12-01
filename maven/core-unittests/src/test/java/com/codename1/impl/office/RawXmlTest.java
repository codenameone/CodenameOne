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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Raw XML a reader kept goes back into what a writer wrote, in schema order, once, and with
/// the namespaces it needs.
class RawXmlTest {
    private static final String NS = "xmlns:w=\"urn:w\"\nxmlns:w14=\"urn:w14\"";

    @Test
    void restoresUnknownChildInOrderWithItsNamespace() {
        String src = "<w:settings " + NS + "><w:zoom/><w14:docId w14:val=\"1\"/><w:defaultTabStop/>"
                + "<w:compat/></w:settings>";
        String out = "<w:settings xmlns:w=\"urn:w\"><w:defaultTabStop/><w:compat/></w:settings>";
        String m = RawXml.merge(src, out, new String[] {"zoom"}, new String[0]);
        assertEquals("<w:settings xmlns:w=\"urn:w\" xmlns:w14=\"urn:w14\"><w14:docId w14:val=\"1\"/>"
                + "<w:defaultTabStop/><w:compat/></w:settings>", m);
        assertEquals(m, RawXml.merge(src, m, new String[] {"zoom"}, new String[0]));
    }

    @Test
    void matchesRepeatedChildrenByIdentityAndKeepsDefaultsOnly() {
        String src = "<w:styles " + NS + "><w:style w:type=\"table\" w:default=\"1\" w:styleId=\"T\">"
                + "<w:tblPr><w:tblInd w:w=\"0\"/></w:tblPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"A\"><w:link w:val=\"AC\"/><w:pPr/></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Gone\"><w:pPr/></w:style></w:styles>";
        String out = "<w:styles xmlns:w=\"urn:w\"><w:style w:type=\"paragraph\" w:styleId=\"A\"><w:pPr/>"
                + "</w:style></w:styles>";
        String m = RawXml.merge(src, out, new String[] {"style", "pPr"}, new String[] {"*w:style"});
        assertTrue(m.indexOf("w:styleId=\"T\"") > 0, m);
        assertTrue(m.indexOf("<w:link w:val=\"AC\"/><w:pPr/>") > 0, m);
        assertTrue(m.indexOf("Gone") < 0, m);
    }

    @Test
    void leavesChildrenThatReferToRelationships() {
        String src = "<a><b r:id=\"rId3\"/><c/></a>";
        assertEquals("<a><c/></a>", RawXml.merge(src, "<a><c/></a>", new String[0], new String[0]));
    }

    @Test
    void descendsToTheLastMatchingChild() {
        String src = "<w:body><w:sectPr><w:x/></w:sectPr><w:sectPr><w:y/></w:sectPr></w:body>";
        String out = "<w:body><w:sectPr/><w:sectPr><w:z/></w:sectPr></w:body>";
        assertEquals("<w:body><w:sectPr/><w:sectPr><w:y/><w:z/></w:sectPr></w:body>",
                RawXml.merge("<d>" + src + "</d>", "<d>" + out + "</d>", new String[0],
                        new String[] {"w:body/w:sectPr$"}).replace("<d>", "").replace("</d>", ""));
    }
}
