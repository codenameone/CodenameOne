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
package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.qrcode.BarcodeImage;
import com.codename1.ui.CN;
import com.codename1.ui.Calendar;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.Layout;

import java.util.TimeZone;

/// The two-dimensional `BarcodeImage` formats (QR, PDF417, Aztec, Data Matrix)
/// and a Code 128 strip, above a `Calendar` in range selection mode pinned to
/// June 2026 with the 8th to the 14th selected, in light and dark.
public class BarcodesAndCalendarRangeScreenshotTest extends DualAppearanceBaseTest {
    // cn1ss-skip: watchos -- captures nothing on these ports (the guard below);
    // scripts/ci/cn1ss-golden-plan.py expects a golden everywhere else.
    @Override
    public boolean runTest() {
        if (CN.isWatch()) {
            System.out.println("CN1SS:INFO:test=BarcodesAndCalendarRange status=SKIPPED reason=phone-layout-on-watch");
            skipAppearances();
            return true;
        }
        return super.runTest();
    }

    @Override
    protected String baseName() {
        return "BarcodesAndCalendarRange";
    }

    @Override
    protected Layout newLayout() {
        return new BorderLayout();
    }

    @Override
    protected void populate(Form form, String suffix) {
        // Millimetres alone leave a low-density device too few pixels for one
        // pixel per module (PDF417 is about 120 modules wide, Code 128 about 100),
        // and BarcodeImage refuses a scale below 1, so each code gets a floor.
        int size = Math.max(CN.convertToPixels(14), 160);
        int wide = Math.max(size, 260);
        Container codes = new Container(new GridLayout(1, 4));
        codes.add(code(BarcodeImage.QR_CODE, "https://www.codenameone.com", size, size));
        codes.add(code(BarcodeImage.PDF417, "CN1-4242", wide, size / 2));
        codes.add(code(BarcodeImage.AZTEC, "CN1-4242", size, size));
        codes.add(code(BarcodeImage.DATA_MATRIX, "CN1-4242", size, size));
        Label strip = code(BarcodeImage.CODE_128, "CN1-0042", Math.max(size * 3, 2 * wide), size / 2);

        Calendar cal = new Calendar(InputComponentsScreenshotTest.utc(2026, java.util.Calendar.JUNE, 1).getTime(),
                TimeZone.getTimeZone("GMT"));
        cal.setRangeSelectionEnabled(true);
        cal.setSelectedDays(java.util.Arrays.asList(InputComponentsScreenshotTest.utc(2026, java.util.Calendar.JUNE, 8),
                InputComponentsScreenshotTest.utc(2026, java.util.Calendar.JUNE, 14)));

        Container body = BoxLayout.encloseY(codes, strip, cal);
        body.setScrollableY(true);
        body.setScrollVisible(false);
        form.add(BorderLayout.CENTER, body);
    }

    private static Label code(int format, String data, int w, int h) {
        Label l = new Label(BarcodeImage.create(format, data, w, h));
        l.setUIID("Container");
        return l;
    }
}
