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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A worksheet's extension list (x14 conditional formats and validations, sparklines) is kept
/// while what it refers to is unchanged, and the stale parts of it go once it is not.
class XlsxSheetExtensionsTest {
    private static final String LINK = "<extLst><ext uri=\"{B025F937-C7B1-47D3-B67F-A62EFF666E3E}\">"
            + "<x14:id>{A}</x14:id></ext></extLst>";
    private static final String MAIN_CF = "<conditionalFormatting sqref=\"A1:A5\"><cfRule type=\"dataBar\" "
            + "priority=\"1\"><dataBar/>" + LINK + "</cfRule></conditionalFormatting>";
    private static final String MAIN_DV = "<dataValidations count=\"1\"><dataValidation sqref=\"B1\"/>"
            + "</dataValidations>";
    private static final String EXT = "<extLst>"
            + "<ext uri=\"{78C0D931-6437-407d-A8EE-F0AAD7539E65}\"><x14:conditionalFormattings>"
            + "<x14:conditionalFormatting><x14:cfRule type=\"dataBar\" id=\"{A}\"/><xm:sqref>A1:A5</xm:sqref>"
            + "</x14:conditionalFormatting><x14:conditionalFormatting><x14:cfRule type=\"iconSet\" id=\"{B}\">"
            + "<x14:iconSet/></x14:cfRule><xm:sqref>C1:C5</xm:sqref></x14:conditionalFormatting>"
            + "</x14:conditionalFormattings></ext>"
            + "<ext uri=\"{CCE6A557-97BC-4b89-ADB6-D9C93CAAB3DF}\"><x14:dataValidations><x14:dataValidation>"
            + "<xm:sqref>D1</xm:sqref></x14:dataValidation></x14:dataValidations></ext>"
            + "<ext uri=\"{05C60535-1F16-4fd2-B633-F4F36F0B64E0}\"><x14:sparklineGroups><x14:sparklineGroup>"
            + "<x14:sparklines><x14:sparkline><xm:f>S!A1:A5</xm:f><xm:sqref>E1</xm:sqref></x14:sparkline>"
            + "</x14:sparklines></x14:sparklineGroup></x14:sparklineGroups></ext>"
            + "<ext uri=\"{OTHER}\"><x15:webExtensions/></ext></extLst>";
    private static final String SRC = "<worksheet><sheetData/>" + MAIN_CF + MAIN_DV + EXT + "</worksheet>";

    @Test
    void unchangedSheetKeepsTheWholeList() {
        String out = "<worksheet><sheetData/>" + MAIN_CF + MAIN_DV + "</worksheet>";
        assertEquals(SRC, PackagePassthrough.sheetExtensions(SRC, out));
    }

    @Test
    void x14RuleLinkedFromADroppedMainRuleGoesTheOthersStay() {
        String out = "<worksheet><sheetData/>" + MAIN_DV + "</worksheet>";
        String r = PackagePassthrough.sheetExtensions(SRC, out);
        assertFalse(r.indexOf("id=\"{A}\"") >= 0, r);
        assertTrue(r.indexOf("id=\"{B}\"") >= 0, r);
        assertFalse(r.indexOf("<xm:sqref>A1:A5</xm:sqref>") >= 0, r);
        assertTrue(r.indexOf("sparklineGroup") >= 0 && r.indexOf("<x14:dataValidation>") >= 0, r);
    }

    @Test
    void editedMainValidationsDropTheX14Ones() {
        String out = "<worksheet><sheetData/>" + MAIN_CF + "<dataValidations count=\"1\">"
                + "<dataValidation sqref=\"B2\"/></dataValidations></worksheet>";
        String r = PackagePassthrough.sheetExtensions(SRC, out);
        assertFalse(r.indexOf("x14:dataValidation") >= 0, r);
        assertTrue(r.indexOf("id=\"{A}\"") >= 0, r);
    }

    @Test
    void movedRowsDropEverythingAddressedAndKeepTheRest() {
        String out = "<worksheet><sheetData/><!--cn1-ext moved--></worksheet>";
        String r = PackagePassthrough.sheetExtensions(SRC, out);
        assertFalse(r.indexOf("<x14:conditionalFormatting") >= 0 || r.indexOf("x14:dataValidation") >= 0
                || r.indexOf("sparkline") >= 0, r);
        assertTrue(r.indexOf("<ext uri=\"{OTHER}\"><x15:webExtensions/></ext>") >= 0, r);
        assertTrue(r.indexOf(MAIN_CF) >= 0, r);
    }

    @Test
    void anotherSheetMovingDropsOnlyWhatNamesASheet() {
        String out = "<worksheet><sheetData/>" + MAIN_CF + MAIN_DV + "<!--cn1-ext elsewhere--></worksheet>";
        String r = PackagePassthrough.sheetExtensions(SRC, out);
        assertFalse(r.indexOf("sparkline") >= 0, r);
        assertTrue(r.indexOf("id=\"{B}\"") >= 0 && r.indexOf("<x14:dataValidation>") >= 0, r);
        assertEquals("<worksheet></worksheet>", PackagePassthrough.withoutExtMark(
                "<worksheet><!--cn1-ext elsewhere--></worksheet>"));
    }
}
