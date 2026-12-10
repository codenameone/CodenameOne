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

import com.codename1.components.CircularSlider;
import com.codename1.components.CountryPicker;
import com.codename1.components.CreditCardField;
import com.codename1.components.RatingBar;
import com.codename1.components.SlideToConfirm;
import com.codename1.ui.CN;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.InputMask;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.Layout;

import java.util.Calendar;
import java.util.Date;
import java.util.TimeZone;

/// The input components: a half-step `RatingBar`, a `CircularSlider`, a
/// `CreditCardField` and a masked phone `TextField`, the two searchable
/// pickers, a range `Picker` with a pinned range and a `SlideToConfirm` at
/// rest, in light and dark.
public class InputComponentsScreenshotTest extends DualAppearanceBaseTest {
    // cn1ss-skip: watchos -- captures nothing on these ports (the guard below);
    // scripts/ci/cn1ss-golden-plan.py expects a golden everywhere else.
    @Override
    public boolean runTest() {
        if (CN.isWatch()) {
            System.out.println("CN1SS:INFO:test=InputComponents status=SKIPPED reason=phone-layout-on-watch");
            skipAppearances();
            return true;
        }
        return super.runTest();
    }

    @Override
    protected String baseName() {
        return "InputComponents";
    }

    @Override
    protected Layout newLayout() {
        return new BorderLayout();
    }

    @Override
    protected void populate(Form form, String suffix) {
        RatingBar rating = new RatingBar(5);
        rating.setStep(0.5f);
        rating.setValue(3.5f);

        CircularSlider dial = new CircularSlider(0, 100);
        dial.setValue(65);

        CreditCardField card = new CreditCardField();
        card.setText("4242424242424242");

        TextField phone = new TextField();
        phone.setInputMask(new InputMask("(999) 999-9999"));
        phone.setText("5551234567");

        Picker fruit = new Picker();
        fruit.setStrings("Apple", "Banana", "Cherry", "Date");
        fruit.setSearchable(true);
        fruit.setHint("Fruit");
        fruit.setSelectedString("Cherry");
        CountryPicker country = new CountryPicker("Country");

        Picker trip = new Picker();
        trip.setRangeSelection(true);
        trip.setRange(localDay(2026, Calendar.JUNE, 8), localDay(2026, Calendar.JUNE, 14));

        SlideToConfirm slide = new SlideToConfirm("Slide to pay");

        Container body = BoxLayout.encloseY(rating, dial, card, phone, fruit, country, trip, slide);
        body.setScrollableY(true);
        body.setScrollVisible(false);
        form.add(BorderLayout.CENTER, body);
    }

    /// Noon on the given day in the device's own time zone. Pickers display
    /// dates in that zone, so this is the same day everywhere -- a fixed UTC
    /// instant is not (noon UTC is the next day at UTC+12 and later).
    static Date localDay(int year, int month, int day) {
        return noon(Calendar.getInstance(), year, month, day);
    }

    /// Noon UTC on the given day, for a component pinned to GMT (the calendar in
    /// BarcodesAndCalendarRangeScreenshotTest), where it is that day in every
    /// device time zone.
    static Date utc(int year, int month, int day) {
        return noon(Calendar.getInstance(TimeZone.getTimeZone("GMT")), year, month, day);
    }

    private static Date noon(Calendar c, int year, int month, int day) {
        c.setTime(new Date(0L));
        c.set(Calendar.YEAR, year);
        c.set(Calendar.MONTH, month);
        c.set(Calendar.DAY_OF_MONTH, day);
        c.set(Calendar.HOUR_OF_DAY, 12);
        return c.getTime();
    }
}
