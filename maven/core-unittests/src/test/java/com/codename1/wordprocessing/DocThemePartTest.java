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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A theme read from a file is written back as it was, and an edit changes only what it edits.
class DocThemePartTest {
    private static final String SRC = "<?xml version=\"1.0\"?><a:theme xmlns:a=\"urn:a\" name=\"X\">"
            + "<a:themeElements><a:clrScheme name=\"X\"><a:dk1><a:srgbClr val=\"000000\"/></a:dk1>"
            + "</a:clrScheme><a:fontScheme name=\"X\"><a:majorFont><a:latin typeface=\"Calibri Light\"/>"
            + "<a:font script=\"Jpan\" typeface=\"M\"/></a:majorFont><a:minorFont>"
            + "<a:latin typeface=\"Calibri\"/></a:minorFont></a:fontScheme><a:fmtScheme name=\"X\">"
            + "<a:effectStyleLst><a:effectStyle><a:effectLst><a:outerShdw blurRad=\"1\"/></a:effectLst>"
            + "</a:effectStyle></a:effectStyleLst></a:fmtScheme></a:themeElements></a:theme>";

    @Test
    void unchangedThemeIsWrittenAsRead() {
        DocTheme t = DocTheme.of("X", null, "Calibri Light", "Calibri").withSource(SRC);
        assertEquals(SRC, DocxWriter.keptTheme(t));
        assertEquals(SRC, DocxWriter.keptTheme(t.withStyleSet(t.styleSet)));
    }

    @Test
    void colourEditReplacesOnlyTheColourScheme() {
        DocTheme t = DocTheme.of("X", null, "Calibri Light", "Calibri").withSource(SRC);
        DocTheme edited = t.withColors(DocTheme.preset("Slice"));
        String w = DocxWriter.keptTheme(edited);
        assertTrue(w.indexOf("<a:outerShdw blurRad=\"1\"/>") > 0, w);
        assertTrue(w.indexOf("<a:font script=\"Jpan\" typeface=\"M\"/>") > 0, w);
        assertTrue(w.indexOf("urn:codenameone:theme") > 0, w);
        assertTrue(w.indexOf("146194") > 0, w);
    }
}
