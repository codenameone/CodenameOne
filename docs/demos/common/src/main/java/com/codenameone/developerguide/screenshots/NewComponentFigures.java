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
package com.codenameone.developerguide.screenshots;

import com.codename1.components.AnimatedNumber;
import com.codename1.components.Avatar;
import com.codename1.components.AvatarGroup;
import com.codename1.components.Banner;
import com.codename1.components.Breadcrumbs;
import com.codename1.components.CircularSlider;
import com.codename1.components.CountryPicker;
import com.codename1.components.CreditCardField;
import com.codename1.components.DateRangePicker;
import com.codename1.components.Paginator;
import com.codename1.components.RatingBar;
import com.codename1.components.SearchablePicker;
import com.codename1.components.SlideToConfirm;
import com.codename1.components.SpanLabel;
import com.codename1.components.SplitButton;
import com.codename1.components.StepFlow;
import com.codename1.components.TypewriterLabel;
import com.codename1.qrcode.BarcodeImage;
import com.codename1.ui.CN;
import com.codename1.ui.Calendar;
import com.codename1.ui.Form;
import com.codename1.ui.InputMask;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;

import java.util.Date;
import java.util.TimeZone;

/// Figures for the component sections the feature-gap work added. Every date
/// is pinned so the figures render the same on any day and in any time zone.
public final class NewComponentFigures {

    private NewComponentFigures() {
    }

    /// One figure: an id and a form filled by `fill`.
    private abstract static class Fig implements GuideFigure {
        private final String id;
        private final String title;

        Fig(String id, String title) {
            this.id = id;
            this.title = title;
        }

        @Override
        public String id() {
            return id;
        }

        abstract void fill(Form f);

        @Override
        public Form build() {
            Form f = new Form(title, BoxLayout.y());
            fill(f);
            f.show();
            return f;
        }
    }

    /// Noon UTC, June 2026.
    static Date june(int day) {
        java.util.Calendar c = java.util.Calendar.getInstance(TimeZone.getTimeZone("GMT"));
        c.setTime(new Date(0L));
        c.set(java.util.Calendar.YEAR, 2026);
        c.set(java.util.Calendar.MONTH, java.util.Calendar.JUNE);
        c.set(java.util.Calendar.DAY_OF_MONTH, day);
        c.set(java.util.Calendar.HOUR_OF_DAY, 12);
        return c.getTime();
    }

    private static Label barcode(int format, String data, int w, int h) {
        Label l = new Label(BarcodeImage.create(format, data, w, h));
        l.setUIID("Container");
        return l;
    }

    public static FigureVariant[] variants() {
        Fig[] figs = {
            new Fig("components-input-mask", "Checkout") {
                @Override
                void fill(Form f) {
                    TextField phone = new TextField("", "Phone");
                    phone.setInputMask(new InputMask("(999) 999-9999"));
                    phone.setText("5551234567");
                    CreditCardField card = new CreditCardField();
                    card.setText("4242424242424242");
                    f.add(new Label("Phone")).add(phone).add(new Label("Card")).add(card);
                }
            },
            new Fig("components-rating-avatars", "Reviews") {
                @Override
                void fill(Form f) {
                    RatingBar rating = new RatingBar(5);
                    rating.setStep(0.5f);
                    rating.setValue(3.5f);
                    Avatar dana = new Avatar("Dana Levi", null);
                    dana.setStatusColor(0x22c55e);
                    AvatarGroup team = new AvatarGroup(3);
                    String[] names = {"Ana Ruiz", "Ben Cole", "Chen Wei", "Dev Patel", "Eli Shaw"};
                    for (int i = 0; i < names.length; i++) {
                        team.addAvatar(new Avatar(names[i], null));
                    }
                    SearchablePicker fruit = new SearchablePicker("Fruit", "Apple", "Banana", "Cherry");
                    fruit.setText("Cherry");
                    f.add(rating).add(FlowLayout.encloseIn(dana, team)).add(fruit);
                }
            },
            new Fig("components-date-range", "Trip") {
                @Override
                void fill(Form f) {
                    DateRangePicker trip = new DateRangePicker();
                    trip.setRange(june(8), june(14));
                    Calendar cal = new Calendar(june(1).getTime(), TimeZone.getTimeZone("GMT"));
                    cal.setRangeSelectionEnabled(true);
                    cal.setRange(june(8), june(14));
                    f.add(trip).add(cal);
                }
            },
            new Fig("components-barcode-image", "Barcodes") {
                @Override
                void fill(Form f) {
                    int s = CN.convertToPixels(16);
                    f.add(FlowLayout.encloseIn(
                            barcode(BarcodeImage.QR_CODE, "https://www.codenameone.com", s, s),
                            barcode(BarcodeImage.AZTEC, "CN1-4242", s, s),
                            barcode(BarcodeImage.DATA_MATRIX, "CN1-4242", s, s)));
                    f.add(barcode(BarcodeImage.PDF417, "CN1-4242", s * 3, s));
                    f.add(barcode(BarcodeImage.CODE_128, "CN1-0042", s * 3, s / 2));
                }
            },
            new Fig("components-country-picker", "Sign up") {
                @Override
                void fill(Form f) {
                    CountryPicker country = new CountryPicker("Country");
                    TextField phone = new TextField("", "Phone number");
                    country.bindPhoneField(phone);
                    f.add(country).add(phone);
                }
            },
            new Fig("components-step-flow", "Checkout") {
                @Override
                void fill(Form f) {
                    StepFlow flow = new StepFlow();
                    flow.setAnimated(false);
                    flow.addStep("Cart", null, new SpanLabel("Three items"))
                            .addStep("Shipping", null, new SpanLabel("1 Main St"))
                            .addStep("Payment", null, new SpanLabel("Card ending 4242"));
                    flow.setCurrentStep(1);
                    f.add(flow);
                }
            },
            new Fig("components-circular-slider", "Thermostat") {
                @Override
                void fill(Form f) {
                    CircularSlider dial = new CircularSlider(10, 30);
                    dial.setValue(22);
                    f.add(dial);
                }
            },
            new Fig("components-paginator", "Results") {
                @Override
                void fill(Form f) {
                    Paginator pages = new Paginator(12);
                    pages.setPage(4);
                    Breadcrumbs crumbs = new Breadcrumbs("Home", "Settings", "Privacy");
                    f.add(crumbs).add(pages);
                }
            },
            new Fig("components-linkify", "About") {
                @Override
                void fill(Form f) {
                    SpanLabel about = new SpanLabel(
                            "Mail help@example.com, call +1 555 123 4567 or visit https://www.codenameone.com");
                    about.setAutoLink(true);
                    f.add(about);
                }
            },
            new Fig("components-small-widgets", "Widgets") {
                @Override
                void fill(Form f) {
                    Banner banner = new Banner("Your trial ends in three days.");
                    banner.setDismissible(true);
                    SplitButton save = new SplitButton("Save");
                    save.addMenuAction("Save as draft", null);
                    AnimatedNumber total = new AnimatedNumber();
                    total.setPrefix("$");
                    total.setValueNow(1280);
                    TypewriterLabel typed = new TypewriterLabel();
                    typed.type("Welcome back");
                    typed.skip();
                    f.add(banner).add(save).add(total).add(typed).add(new SlideToConfirm("Slide to pay"));
                }
            }
        };
        FigureVariant[] out = new FigureVariant[figs.length];
        for (int i = 0; i < figs.length; i++) {
            out[i] = new FigureVariant(figs[i], FigureDevice.ANDROID, false, figs[i].id() + ".png");
        }
        return out;
    }
}
