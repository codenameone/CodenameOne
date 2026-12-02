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
package com.codename1.wordprocessing;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// Paragraph properties a DOCX states directly that equal what the model assumes, kept so a
/// save does not let the paragraph's style take them back.
class DocxStatedPropsTest extends UITestBase {
    @Test
    void zeroIndentsAndNumberingZeroAreStatedAgain() throws IOException {
        Document d = TextBreakTest.body("<w:p><w:pPr><w:numPr><w:ilvl w:val=\"0\"/>"
                + "<w:numId w:val=\"0\"/></w:numPr><w:ind w:left=\"0\" w:firstLine=\"0\"/></w:pPr>"
                + "<w:r><w:t>a</w:t></w:r></w:p><w:p><w:r><w:t>b</w:t></w:r></w:p>");
        String xml = TextBreakTest.documentXml(d);
        assertTrue(xml.indexOf("<w:numId w:val=\"0\"/>") > 0, xml);
        assertTrue(xml.indexOf("<w:ind w:left=\"0\" w:right=\"0\" w:firstLine=\"0\"/>") > 0, xml);
        // the plain paragraph gains neither
        assertTrue(TextBreakTest.count(xml, "<w:ind ") == 1, xml);
        assertTrue(TextBreakTest.count(xml, "<w:numPr>") == 1, xml);
    }
}
