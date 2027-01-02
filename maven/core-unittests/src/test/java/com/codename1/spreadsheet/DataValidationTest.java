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
package com.codename1.spreadsheet;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Data validation: entries refused, choices offered, undo, rows inserted and both file formats.
class DataValidationTest {
    private static Workbook book() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("Data");
        s.setCellValue(0, 5, "Red");
        s.setCellValue(1, 5, "Green");
        s.setCellValue(2, 5, "Blue");
        s.addDataValidation(DataValidation.list(0, 0, 9, 0, "Yes, No,Maybe"));
        s.addDataValidation(DataValidation.between(DataValidation.WHOLE, 0, 1, 9, 1, 1, 10).withMessage("1 to 10"));
        s.addDataValidation(DataValidation.list(0, 2, 9, 2, "$F$1:$F$3"));
        s.addDataValidation(DataValidation.between(DataValidation.TEXT_LENGTH, 0, 3, 9, 3, 2, 4));
        return book;
    }

    @Test
    void refusesWhatTheRuleDoesNot() {
        Sheet s = book().getSheet(0);
        final String[] told = new String[1];
        s.setValidationListener((sheet, row, column, message) -> told[0] = message);
        s.setValueAt(1, 0, "maybe");
        assertEquals("maybe", String.valueOf(s.getCellValue(1, 0)));
        s.setValueAt(1, 0, "Perhaps");
        assertEquals("maybe", String.valueOf(s.getCellValue(1, 0)), "refused entry is not written");
        assertNotNull(told[0]);
        s.setValueAt(1, 1, "11");
        assertEquals("1 to 10", told[0]);
        assertNull(s.refusal(1, 1, "7"));
        assertNotNull(s.refusal(1, 1, "7.5"));
        assertNull(s.refusal(1, 2, "green"));
        assertNotNull(s.refusal(1, 2, "Purple"));
        assertNull(s.refusal(1, 3, "abc"));
        assertNotNull(s.refusal(1, 3, "abcdef"));
        assertNull(s.refusal(1, 1, "=A1*2"), "a formula is accepted");
        assertNull(s.refusal(20, 1, "anything"), "outside every range");
        assertEquals(Arrays.asList("Red", "Green", "Blue"), s.getValidationChoices(4, 2));
        assertEquals(Arrays.asList("Yes", "No", "Maybe"), s.getValidationChoices(4, 0));
    }

    @Test
    void undoAndInsertedRows() {
        Workbook b = book();
        Sheet s = b.getSheet(0);
        b.getHistory();
        s.addDataValidation(DataValidation.list(20, 0, 20, 0, "A,B"));
        assertEquals(5, s.getDataValidations().size());
        b.getHistory().undo();
        assertEquals(4, s.getDataValidations().size());
        s.insertRows(0, 2);
        assertEquals(2, s.getDataValidations().get(0).getFirstRow());
        assertEquals(11, s.getDataValidations().get(0).getLastRow());
        b.getHistory().undo();
        assertEquals(0, s.getDataValidations().get(0).getFirstRow());
    }

    @Test
    void xlsxAndOds() throws IOException {
        Workbook b = book();
        for (Workbook.Format f : new Workbook.Format[] {Workbook.Format.XLSX, Workbook.Format.ODS}) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.write(out, f);
            Workbook back = Workbook.read(new ByteArrayInputStream(out.toByteArray()), f);
            List<DataValidation> got = back.getSheet(0).getDataValidations();
            assertEquals(4, got.size(), f + " rules");
            Sheet s = back.getSheet(0);
            assertEquals(Arrays.asList("Yes", "No", "Maybe"), s.getValidationChoices(3, 0), f + " list");
            assertEquals(Arrays.asList("Red", "Green", "Blue"), s.getValidationChoices(3, 2), f + " range list");
            assertEquals("1 to 10", s.getDataValidation(5, 1).getMessage(), f + " message");
            assertNotNull(s.refusal(5, 1, "12"), f + " bounds");
            assertTrue(s.refusal(5, 3, "abc") == null && s.refusal(5, 3, "abcdef") != null, f + " length");
            assertEquals(9, s.getDataValidation(9, 1).getLastRow(), f + " range");
        }
    }
}
