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
package com.codename1.impl.office;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The unused data styles of a text document are put back where the written part lacks them,
/// and a name the written part already has is left as written.
class PackagePassthroughDataStylesTest {
    private static final String DATE = "<number:date-style style:name=\"N36\" number:automatic-order=\"true\">"
            + "<number:day/><number:text>.</number:text><number:month/></number:date-style>";
    private static final String MINE = "<number:number-style style:name=\"N1\"><number:number/>"
            + "</number:number-style>";
    private static final String THEIRS = "<number:number-style style:name=\"N1\">"
            + "<number:number number:decimal-places=\"2\"/></number:number-style>";

    @Test
    void spreadsheetIterationSettingsComeBack() {
        String it = "<table:iteration table:status=\"enable\" table:steps=\"50\"/>";
        String src = "<table:calculation-settings table:automatic-find-labels=\"false\">" + it
                + "</table:calculation-settings>";
        String bare = "<x><table:calculation-settings table:case-sensitive=\"false\"/></x>";
        assertEquals("<x><table:calculation-settings table:case-sensitive=\"false\">" + it
                + "</table:calculation-settings></x>", PackagePassthrough.odsIteration(src, bare));
        String dated = "<table:calculation-settings><table:null-date/></table:calculation-settings>";
        assertEquals("<table:calculation-settings><table:null-date/>" + it
                + "</table:calculation-settings>", PackagePassthrough.odsIteration(src, dated));
        // nothing to add when the source states none
        assertEquals(bare, PackagePassthrough.odsIteration("<table:calculation-settings/>", bare));
    }

    @Test
    void missingCommonDataStylesAreAdded() {
        String src = "<office:document-styles><office:styles>" + DATE + THEIRS
                + "</office:styles></office:document-styles>";
        String out = "<office:document-styles xmlns:number=\"n\"><office:styles>" + MINE
                + "</office:styles></office:document-styles>";
        String r = PackagePassthrough.textDataStyles(src, out);
        assertTrue(r.indexOf(DATE + "</office:styles>") >= 0, r);
        assertTrue(r.indexOf(MINE) >= 0, r);
        assertEquals(-1, r.indexOf(THEIRS), r);
    }

    @Test
    void automaticDataStylesOfTheContentAreAdded() {
        String src = "<office:document-content><office:automatic-styles>" + DATE
                + "</office:automatic-styles></office:document-content>";
        String out = "<office:document-content xmlns:number=\"n\"><office:automatic-styles>"
                + "</office:automatic-styles></office:document-content>";
        String r = PackagePassthrough.textDataStyles(src, out, "office:automatic-styles");
        assertTrue(r.indexOf("<office:automatic-styles>" + DATE + "</office:automatic-styles>") >= 0, r);
    }

    @Test
    void unchangedWithoutNumberPrefixOrContainer() {
        String src = "<office:styles>" + DATE + "</office:styles>";
        String noPrefix = "<office:styles></office:styles>";
        assertEquals(noPrefix, PackagePassthrough.textDataStyles(src, noPrefix));
        String noContainer = "<x xmlns:number=\"n\"/>";
        assertEquals(noContainer, PackagePassthrough.textDataStyles(src, noContainer));
        assertEquals(noContainer, PackagePassthrough.textDataStyles("<a/>", noContainer));
    }
}
