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
package com.codename1.pdf;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Font;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/// A port that keeps its fonts out of the file system (iOS) hands their files to a PDF export
/// through Font.getSystemFontData; every other port answers null.
class SystemFontDataTest extends UITestBase {

    @FormTest
    void systemFontDataComesFromThePort() throws IOException {
        assertNull(Font.getSystemFontData("NoSuchFont"));
        assertNull(Font.getSystemFontData(null));
        byte[] otf = CffSubsetTest.otf(CffSubsetTest.cff(true, 10), 10);
        implementation.putSystemFontData("Test-Regular", otf);
        try {
            byte[] data = Font.getSystemFontData("Test-Regular");
            assertEquals(otf.length, data.length);
            PdfFont f = PdfFont.loadTrueType(data);
            assertEquals(true, f.canDisplay('A'));
        } finally {
            implementation.putSystemFontData("Test-Regular", null);
        }
    }
}
