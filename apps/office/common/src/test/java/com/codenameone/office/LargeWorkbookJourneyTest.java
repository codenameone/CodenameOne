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
package com.codenameone.office;

import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.ui.OfficeScreensTest;
import java.io.ByteArrayOutputStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A workbook past core's one million cells opens in the app, and one past what this device
/// has memory for is refused with a sentence that says what to do, not with core's text.
@CodenameOneTest
public class LargeWorkbookJourneyTest {
    private static OfficeApp app;
    private static String path;

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        // 40,000 rows by 30 columns: 1.2 million cells, over core's default
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("Data");
        for (int r = 0; r < 40000; r++) {
            for (int c = 0; c < 30; c++) {
                s.setCellValue(r, c, Double.valueOf(r + c));
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        wb.write(out, Workbook.Format.XLSX);
        path = KeyFixture.write("large-workbook.xlsx", out.toByteArray());
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void restore() throws Exception {
        PartEditors.sizeCellLimit();
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
    }

    @Test
    public void aWorkbookOverAMillionCellsOpens() throws Exception {
        final String[] problem = new String[1];
        long t0 = System.nanoTime();
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        System.out.println("LARGE_WORKBOOK open ms=" + (System.nanoTime() - t0) / 1000000);
        assertNull(problem[0]);
    }

    @Test
    public void aWorkbookTooLargeForTheDeviceIsExplained() throws Exception {
        final String[] problem = new String[1];
        Workbook.setCellLimit(100000);
        try {
            UserInput.onEdt(() -> problem[0] = app.openPath(path));
        } finally {
            PartEditors.sizeCellLimit();
        }
        assertTrue(problem[0] != null && problem[0].startsWith("This spreadsheet is too large"), problem[0]);
        assertFalse(problem[0].indexOf("setCellLimit") >= 0, problem[0]);
    }
}
