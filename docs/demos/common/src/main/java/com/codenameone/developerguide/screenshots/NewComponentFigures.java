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
import com.codename1.components.IconMorph;
import com.codename1.components.ImageViewer;
import com.codename1.components.Paginator;
import com.codename1.components.RatingBar;
import com.codename1.components.SlideToConfirm;
import com.codename1.components.SpanLabel;
import com.codename1.components.SplitButton;
import com.codename1.components.StepFlow;
import com.codename1.components.SwipeDeck;
import com.codename1.components.TypewriterLabel;
import com.codename1.components.ZoomContainer;
import com.codename1.qrcode.BarcodeImage;
import com.codename1.ui.CN;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.Calendar;
import com.codename1.ui.Component;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.InputMask;
import com.codename1.ui.Label;
import com.codename1.ui.Sheet;
import com.codename1.ui.TextField;
import com.codename1.ui.Toolbar;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;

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

    /// A striped picture, the same on every run, for the zoom and crop figures.
    static Image pattern(int w, int h) {
        Image img = Image.createImage(w, h, 0xff1e3a5f);
        Graphics g = img.getGraphics();
        int[] colors = {0xff3b82f6, 0xfff59e0b, 0xff10b981, 0xffef4444};
        for (int i = 0; i < 8; i++) {
            g.setColor(colors[i % colors.length]);
            g.fillRect(i * w / 8, 0, w / 16, h);
        }
        g.setColor(0xffffffff);
        g.fillRect(0, h / 2 - 2, w, 4);
        return img;
    }

    private static Label card(String text, int color) {
        Label l = new Label(text);
        l.getAllStyles().setBgColor(color);
        l.getAllStyles().setBgTransparency(255);
        l.getAllStyles().setFgColor(0xffffff);
        l.getAllStyles().setAlignment(Label.CENTER);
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
                    // the form would focus the first field and paint its caret
                    phone.setFocusable(false);
                    card.setFocusable(false);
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
                    Picker fruit = new Picker();
                    fruit.setStrings("Apple", "Banana", "Cherry");
                    fruit.setSearchable(true);
                    fruit.setHint("Fruit");
                    fruit.setSelectedString("Cherry");
                    f.add(rating).add(FlowLayout.encloseIn(dana, team)).add(fruit);
                }
            },
            new Fig("components-date-range", "Trip") {
                @Override
                void fill(Form f) {
                    Picker trip = new Picker();
                    trip.setRangeSelection(true);
                    trip.setRange(june(8), june(14));
                    Calendar cal = new Calendar(june(1).getTime(), TimeZone.getTimeZone("GMT"));
                    cal.setRangeSelectionEnabled(true);
                    cal.setSelectedDays(java.util.Arrays.asList(june(8), june(14)));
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
            new Fig("components-icon-morph", "Player") {
                @Override
                void fill(Form f) {
                    IconMorph play = new IconMorph(FontImage.MATERIAL_PLAY_ARROW, FontImage.MATERIAL_PAUSE);
                    IconMorph pause = new IconMorph(FontImage.MATERIAL_PLAY_ARROW, FontImage.MATERIAL_PAUSE);
                    pause.setMorphed(true, false);
                    IconMorph menu = new IconMorph(FontImage.MATERIAL_MENU, FontImage.MATERIAL_ARROW_BACK);
                    IconMorph back = new IconMorph(FontImage.MATERIAL_MENU, FontImage.MATERIAL_ARROW_BACK);
                    back.setMorphed(true, false);
                    f.add(GridLayout.encloseIn(2, new Label("Before"), new Label("After"), play, pause, menu, back));
                }
            },
            new Fig("components-large-title", "Inbox") {
                @Override
                void fill(Form f) {
                    Toolbar tb = f.getToolbar();
                    if (tb == null) {
                        tb = new Toolbar();
                        f.setToolbar(tb);
                    }
                    tb.setTitle("Inbox");
                    tb.setLargeTitle(true);
                    for (int i = 1; i <= 6; i++) {
                        f.add(new Label("Message " + i));
                    }
                }
            },
            new Fig("components-sheet-detents", "Map") {
                @Override
                void fill(Form f) {
                    for (int i = 1; i <= 12; i++) {
                        f.add(new Label("Stop " + i));
                    }
                }

                @Override
                public boolean fillsViewport() {
                    return true;
                }

                @Override
                public void afterShow(Form form) {
                    Sheet sheet = new Sheet(null, "Directions");
                    sheet.getContentPane().setLayout(BoxLayout.y());
                    sheet.getContentPane().add(new SpanLabel("Head north on Main St for 300 meters."));
                    sheet.getContentPane().add(new SpanLabel("Turn right onto Harbor Rd."));
                    sheet.setDetents(0.3f, 0.6f, 1f);
                    sheet.setDetentIndex(1);
                    sheet.show(0);
                    GuideFigure.settleAnimations(800);
                }
            },
            new Fig("components-swipe-deck", "Discover") {
                @Override
                void fill(Form f) {
                    SwipeDeck deck = new SwipeDeck();
                    deck.addCard(card("Lisbon", 0x3b82f6));
                    deck.addCard(card("Porto", 0x10b981));
                    deck.addCard(card("Faro", 0xf59e0b));
                    deck.setPreferredH(CN.convertToPixels(40));
                    f.add(deck);
                }
            },
            new Fig("components-zoom-container", "Zoom") {
                @Override
                void fill(Form f) {
                    ZoomContainer zoom = new ZoomContainer(new Label(pattern(400, 300)));
                    zoom.setPreferredH(CN.convertToPixels(40));
                    f.add(zoom);
                }

                @Override
                public void afterShow(Form form) {
                    Component c = form.getContentPane().getComponentAt(0);
                    if (c instanceof ZoomContainer) {
                        ((ZoomContainer) c).setScale(2f);
                    }
                }
            },
            new Fig("components-image-cropper", "Crop") {
                @Override
                void fill(Form f) {
                    ImageViewer cropper = new ImageViewer(pattern(600, 400));
                    cropper.setCropMode(true);
                    cropper.setCropAspectRatio(1f);
                    cropper.setCropCircle(true);
                    cropper.setPreferredH(CN.convertToPixels(40));
                    f.add(cropper);
                }
            },
            new Fig("components-action-sheet", "Photo") {
                @Override
                void fill(Form f) {
                    f.add(new Label(pattern(400, 300)));
                }

                @Override
                public boolean fillsViewport() {
                    return true;
                }

                @Override
                public void afterShow(Form form) {
                    Sheet sheet = new Sheet(null, "Photo");
                    sheet.addAction("Share", null);
                    sheet.addAction("Duplicate", null);
                    sheet.addDestructiveAction("Delete", null);
                    sheet.show();
                    GuideFigure.settleAnimations(1200);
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
