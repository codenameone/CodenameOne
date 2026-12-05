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
package com.codenameone.developerguide.snippets;

import com.codename1.components.Avatar;
import com.codename1.components.CountryPicker;
import com.codename1.components.IconMorph;
import com.codename1.ui.FontImage;
import com.codename1.ui.spinner.Picker;
import com.codename1.components.AvatarGroup;
import com.codename1.components.CreditCardField;
import com.codename1.components.RatingBar;
import com.codename1.ui.InputMask;
import com.codename1.ui.Sheet;
import com.codename1.components.ToastBar;
import com.codename1.components.SpanLabel;
import com.codename1.components.StepFlow;
import com.codename1.components.ActivityTimeline;
import com.codename1.components.AudioWaveform;
import com.codename1.components.Chip;
import com.codename1.components.ChipInput;
import com.codename1.components.CircularProgress;
import com.codename1.components.ColorPicker;
import com.codename1.components.EmojiPicker;
import com.codename1.components.ExpandableText;
import com.codename1.components.MentionField;
import com.codename1.components.ScaleImageLabel;
import com.codename1.components.SwipeDeck;
import com.codename1.components.ZoomContainer;
import com.codename1.components.ImageViewer;
import com.codename1.components.CircularSlider;
import com.codename1.io.Log;
import java.util.List;
import com.codename1.ui.table.DefaultTableModel;
import com.codename1.ui.table.DataGrid;
import com.codename1.util.Linkify;
import com.codename1.components.SlideToConfirm;
import com.codename1.components.AnimatedNumber;
import com.codename1.components.TypewriterLabel;
import com.codename1.components.Confetti;
import com.codename1.components.Banner;
import com.codename1.components.Breadcrumbs;
import com.codename1.components.SplitButton;
import com.codename1.components.Paginator;
import com.codename1.qrcode.BarcodeImage;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.Button;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.MasonryLayout;
import com.codename1.components.RangeSlider;

/** Compiled source snippets for the input, progress and layout sections of the components chapter. */
public class InputAndProgressSnippets {

    public void rangeSlider() {
        // tag::range-slider[]
        Form form = new Form("Filters", BoxLayout.y());
        Label summary = new Label("$100 - $350");
        RangeSlider price = new RangeSlider(0, 500, 100, 350);
        price.setStep(10);
        price.addActionListener(e -> summary.setText(
                "$" + price.getLowerValue() + " - $" + price.getUpperValue()));
        form.addAll(summary, price);
        form.show();
        // end::range-slider[]
    }

    public void chips() {
        // tag::chips[]
        Form form = new Form("Chips", BoxLayout.y());
        Container filters = new Container(new FlowLayout());
        Chip unread = new Chip("Unread").setSelectable(true);
        unread.addActionListener(e -> Log.p("Unread filter: " + unread.isSelected()));
        Chip travel = new Chip("Travel").setRemovable(true);
        travel.addRemoveListener(e -> filters.removeComponent(travel));
        filters.add(unread).add(travel);
        form.add(filters);
        form.show();
        // end::chips[]
    }

    public void chipInput() {
        // tag::chip-input[]
        Form form = new Form("Tags", BoxLayout.y());
        ChipInput tags = new ChipInput();
        tags.setHint("Add a tag");
        tags.setSeparators(", ");
        tags.addValue("design");
        tags.addActionListener(e -> Log.p("Tags: " + tags.getValues()));
        form.add(tags);
        form.show();
        // end::chip-input[]
    }

    public void colorPicker() {
        // tag::color-picker[]
        Form form = new Form("Accent color", BoxLayout.y());
        Label preview = new Label("Preview");
        preview.getAllStyles().setBgTransparency(255);
        ColorPicker picker = new ColorPicker(0x3b82f6);
        picker.setPresets(0xef4444, 0xf59e0b, 0x10b981, 0x3b82f6, 0x8b5cf6);
        picker.addActionListener(e -> {
            preview.getAllStyles().setBgColor(picker.getColor());
            preview.repaint();
        });
        form.addAll(picker, preview);
        form.show();
        // end::color-picker[]
    }

    public void colorPickerDialog() {
        // tag::color-picker-dialog[]
        Integer chosen = ColorPicker.showDialog("Highlight", 0xffcc00);
        if (chosen != null) {
            Log.p("Picked " + ColorPicker.toHex(chosen));
        }
        // end::color-picker-dialog[]
    }

    public void circularProgress() {
        // tag::circular-progress[]
        Form form = new Form("Upload", BoxLayout.y());
        CircularProgress upload = new CircularProgress(0);
        upload.setRingSize(16, 2);
        form.add(upload);
        form.show();
        // as the work advances
        upload.setProgress(65);
        // or a label of your own instead of the percentage
        upload.setText("3 of 5");
        // end::circular-progress[]
    }

    public void audioWaveform() {
        // tag::audio-waveform[]
        Form form = new Form("Voice message", BoxLayout.y());
        // 16-bit samples, normally decoded from the recording
        short[] pcm = new short[4800];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = (short) (Math.sin(i / 40.0) * 12000 * Math.sin(i / 900.0));
        }
        AudioWaveform wave = new AudioWaveform(AudioWaveform.levelsFromPcm(pcm, 48));
        wave.setSeekable(true);
        wave.addActionListener(e -> Log.p("Seek to " + wave.getProgress()));
        form.add(wave);
        form.show();
        // while playing, unless the user is dragging
        if (!wave.isSeeking()) {
            wave.setProgress(0.25f);
        }
        // end::audio-waveform[]
    }

    public void expandableText() {
        // tag::expandable-text[]
        Form form = new Form("Review", BoxLayout.y());
        String review = "The battery lasts a full day of heavy use, the screen is bright "
                + "enough to read outdoors and the camera is quick to focus, even in low light.";
        ExpandableText text = new ExpandableText(review, 3);
        text.setLinkText("More", "Less");
        form.add(text);
        form.show();
        // end::expandable-text[]
    }

    public void activityTimeline() {
        // tag::activity-timeline[]
        Form form = new Form("Order", BoxLayout.y());
        ActivityTimeline tracking = new ActivityTimeline()
                .addStep("Order placed", "We received your order", "9:02", ActivityTimeline.DONE)
                .addStep("Shipped", "Left the warehouse", "13:40", ActivityTimeline.DONE)
                .addStep("Out for delivery", null, null, ActivityTimeline.CURRENT)
                .addStep("Delivered", null, null, ActivityTimeline.PENDING);
        form.add(tracking);
        form.show();
        // when the status changes
        tracking.setState(2, ActivityTimeline.DONE);
        tracking.setState(3, ActivityTimeline.CURRENT);
        // end::activity-timeline[]
    }

    public void activityTimelineHorizontal() {
        // tag::activity-timeline-horizontal[]
        Form form = new Form("Checkout", BoxLayout.y());
        ActivityTimeline checkout = new ActivityTimeline(true)
                .addStep("Cart", null, null, ActivityTimeline.DONE)
                .addStep("Shipping", null, null, ActivityTimeline.CURRENT)
                .addStep("Payment", null, null, ActivityTimeline.PENDING)
                .addStep("Review", null, null, ActivityTimeline.PENDING);
        form.add(checkout);
        form.show();
        // end::activity-timeline-horizontal[]
    }

    public void inputMask() {
        // tag::input-mask[]
        TextField phone = new TextField();
        phone.setInputMask(new InputMask("(999) 999-9999"));
        CreditCardField card = new CreditCardField();
        Button pay = new Button("Pay");
        card.addDataChangedListener((type, index) -> pay.setEnabled(card.isValidNumber()));
        // end::input-mask[]
    }

    public void ratingAndAvatars() {
        // tag::rating-avatars[]
        RatingBar rating = new RatingBar(5);
        rating.setStep(0.5f);
        rating.addActionListener(e -> Log.p("Rated " + rating.getValue()));

        AvatarGroup team = new AvatarGroup(4);
        team.addAvatar(new Avatar("Ada Lovelace", null));
        team.addAvatar(new Avatar("Grace Hopper", null));
        team.addAvatar(new Avatar("Alan Turing", null));

        Picker currency = new Picker();
        currency.setStrings("USD", "EUR", "GBP", "JPY");
        currency.setSearchable(true);
        currency.setHint("Currency");
        currency.addActionListener(e -> Log.p("Picked " + currency.getSelectedString()));
        // end::rating-avatars[]
    }

    public void dateRange() {
        // tag::date-range[]
        Picker stay = new Picker();
        stay.setRangeSelection(true);
        stay.setHint("Check-in - Check-out");
        stay.addActionListener(e -> Log.p("From " + stay.getRangeStart() + " to " + stay.getRangeEnd()));
        // end::date-range[]
    }

    public void largeTitle() {
        // tag::large-title[]
        Form form = new Form("Inbox", BoxLayout.y());
        form.getToolbar().setLargeTitle(true);
        for (int i = 0; i < 40; i++) {
            form.add(new Label("Message " + i));
        }
        form.show();
        // end::large-title[]
    }

    public void collapsingHeader() {
        // tag::collapsing-header[]
        Image cover = Image.createImage(1200, 600, 0xff3f6e8c);
        Form form = new Form("Lisbon", BoxLayout.y());
        form.getToolbar().setCollapsingHeader(new ScaleImageLabel(cover));
        form.add(new SpanLabel("Seven hills, yellow trams and the best custard tarts."));
        form.show();
        // end::collapsing-header[]
    }

    public void sheetDetents() {
        // tag::sheet-detents[]
        Sheet sheet = new Sheet(null, "Directions");
        sheet.getContentPane().add(new SpanLabel("Head north on Main St"));
        sheet.setDetents(0.3f, 0.6f, 1f);
        sheet.addDetentListener(e -> Log.p("Now at detent " + sheet.getDetentIndex()));
        sheet.show();
        // end::sheet-detents[]
    }

    public void stepFlow() {
        // tag::step-flow[]
        Form form = new Form("Checkout", new BorderLayout());
        TextField address = new TextField("", "Address");
        StepFlow flow = new StepFlow()
                .addStep("Shipping", "Where it goes", BoxLayout.encloseY(address))
                .addStep("Payment", null, new SpanLabel("Card ending 4242"))
                .addStep("Review", null, new SpanLabel("Total 42.00"));
        flow.setStepValidator((f, step) -> step != 0 || address.getText().length() > 0);
        flow.addFinishListener(e -> ToastBar.showInfoMessage("Order placed"));
        form.add(BorderLayout.CENTER, flow);
        form.show();
        // end::step-flow[]
    }

    public void emojiPicker() {
        // tag::emoji-picker[]
        Form form = new Form("Message", new BorderLayout());
        TextField message = new TextField();
        EmojiPicker emoji = new EmojiPicker();
        emoji.bindTo(message);
        form.add(BorderLayout.NORTH, message);
        form.add(BorderLayout.CENTER, emoji);
        form.show();
        // end::emoji-picker[]
    }

    public void mentionField() {
        // tag::mention-field[]
        Form form = new Form("Comment", BoxLayout.y());
        MentionField comment = new MentionField();
        comment.setCandidates("Ada Lovelace", "Alan Turing", "Grace Hopper");
        comment.getTextField().setHint("Write a comment");
        comment.addActionListener(e -> Log.p("Will notify " + comment.getMentions()));
        form.add(comment);
        form.show();
        // end::mention-field[]
    }

    public void masonry() {
        // tag::masonry[]
        Form form = new Form("Gallery", new BorderLayout());
        Container feed = new Container(new MasonryLayout(2));
        feed.setScrollableY(true);
        int[] heights = {240, 160, 300, 200, 180, 260};
        for (int h : heights) {
            // stands in for a downloaded photo
            Image photo = Image.createImage(200, h, 0xff90caf9);
            feed.add(new ScaleImageLabel(photo));
        }
        form.add(BorderLayout.CENTER, feed);
        form.show();
        // end::masonry[]
    }

    public void masonryAdaptive() {
        // tag::masonry-adaptive[]
        MasonryLayout layout = new MasonryLayout(2);
        layout.setMinimumColumnWidth(40);
        layout.setGap(2);
        Container feed = new Container(layout);
        // end::masonry-adaptive[]
        feed.setScrollableY(true);
    }

    public void barcodes() {
        // tag::barcodes[]
        Form form = new Form("Shipping label", BoxLayout.y());
        // the check digit is added for 12 digits, and verified for 13
        Image ean = BarcodeImage.create(BarcodeImage.EAN_13, "400638133393", 600, 200);
        Image tracking = BarcodeImage.create(BarcodeImage.CODE_128, "SHIP-2024-000417", 600, 160);
        Image part = BarcodeImage.create(BarcodeImage.DATA_MATRIX, "PART-0042 LOT 7", 240, 240);
        form.add(new Label(ean)).add(new Label(tracking)).add(new Label(part));
        form.show();
        // end::barcodes[]
    }

    public void stackedBarcodes() {
        // tag::stacked-barcodes[]
        Form form = new Form("Boarding pass", BoxLayout.y());
        Image pass = BarcodeImage.create(BarcodeImage.PDF417, "M1DOE/JANE EABC123 TLVJFKLY 0001", 600, 200);
        Image ticket = BarcodeImage.create(BarcodeImage.AZTEC, "TICKET 4471-0093", 240, 240);
        form.add(new Label(pass)).add(new Label(ticket));
        form.show();
        // end::stacked-barcodes[]
    }

    public void countryPicker() {
        // tag::country-picker[]
        Form form = new Form("Sign up", BoxLayout.y());
        CountryPicker country = new CountryPicker();
        TextField phone = new TextField("", "Phone", 20, TextField.PHONENUMBER);
        // picking a country writes its dialing code at the start of the phone field
        country.bindPhoneField(phone);
        country.setSelectedCountryCode("US");
        country.addActionListener(e -> Log.p("Country " + country.getSelectedCountryCode()));
        form.add(country).add(phone);
        form.show();
        // end::country-picker[]
    }

    public void iconMorph() {
        // tag::icon-morph[]
        Form form = new Form("Player", new FlowLayout());
        IconMorph play = new IconMorph(FontImage.MATERIAL_PLAY_ARROW, FontImage.MATERIAL_PAUSE);
        play.addActionListener(e -> Log.p(play.isMorphed() ? "Playing" : "Paused"));
        IconMorph menu = new IconMorph(FontImage.MATERIAL_MENU, FontImage.MATERIAL_ARROW_BACK);
        menu.setRotation(180);
        form.add(play).add(menu);
        form.show();
        // end::icon-morph[]
    }

    public void swipeDeck() {
        // tag::swipe-deck[]
        SwipeDeck deck = new SwipeDeck();
        deck.addCard(new Label("First"));
        deck.addCard(new Label("Second"));
        deck.addCard(new Label("Third"));
        deck.setSwipeListener((card, direction) ->
                Log.p(direction == SwipeDeck.RIGHT ? "Liked" : "Passed"));
        Button undo = new Button("Undo");
        undo.addActionListener(e -> deck.undo());
        // end::swipe-deck[]
    }

    public void zoomContainer() {
        // tag::zoom-container[]
        Label picture = new Label(Image.createImage(400, 300, 0xff336699));
        ZoomContainer zoom = new ZoomContainer(picture);
        zoom.setMaxScale(4f);
        Form f = new Form("Zoom", new BorderLayout());
        f.add(BorderLayout.CENTER, zoom);
        // end::zoom-container[]
        f.show();
    }

    public void imageCropper() {
        // tag::image-cropper[]
        ImageViewer cropper = new ImageViewer(Image.createImage(600, 400, 0xff336699));
        cropper.setCropMode(true);
        cropper.setCropAspectRatio(1f);
        cropper.setCropCircle(true);
        Button done = new Button("Use photo");
        done.addActionListener(e -> {
            Image avatar = cropper.getCroppedImage();
            Log.p("Cropped to " + avatar.getWidth() + "x" + avatar.getHeight());
        });
        // end::image-cropper[]
    }

    public void circularSlider() {
        // tag::circular-slider[]
        CircularSlider dial = new CircularSlider(10, 30);
        dial.setValue(21);
        dial.addActionListener(e -> Log.p("Thermostat at " + dial.getValue()));
        // end::circular-slider[]
    }

    public void paginator() {
        // tag::paginator[]
        Object[][] rows = new Object[95][];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = new Object[]{"Order " + (i + 1)};
        }
        DataGrid grid = new DataGrid(new DefaultTableModel(new String[]{"Order"}, rows));
        grid.setPageSize(20);
        Paginator pages = new Paginator(grid.getPageCount());
        pages.addActionListener(e -> grid.setPage(pages.getPage()));
        Form form = new Form("Orders", new BorderLayout());
        form.add(BorderLayout.CENTER, grid);
        form.add(BorderLayout.SOUTH, pages);
        form.show();
        // end::paginator[]
    }

    public void linkify() {
        // tag::linkify[]
        String message = "Write to help@example.com or visit www.codenameone.com";
        SpanLabel about = new SpanLabel(message);
        about.setAutoLink(true);
        List<Linkify.Link> links = Linkify.find(message);
        Log.p("Found " + links.size() + " links, the first opens " + links.get(0).getUri());
        // end::linkify[]
    }

    public void actionSheet() {
        // tag::action-sheet[]
        Sheet sheet = new Sheet(null, "Photo");
        sheet.addAction("Share", e -> Log.p("Share"));
        sheet.addAction("Duplicate", e -> Log.p("Duplicate"));
        sheet.addDestructiveAction("Delete", e -> Log.p("Delete"));
        sheet.show();
        // end::action-sheet[]
    }

    public void smallWidgets() {
        // tag::small-widgets[]
        Form form = new Form("Checkout", BoxLayout.y());
        Banner offline = new Banner("You are offline. The order is sent when you reconnect.");
        offline.addAction("Retry", e -> Log.p("Retry"));
        offline.setDismissible(true);

        Breadcrumbs crumbs = new Breadcrumbs("Shop", "Cart", "Checkout");
        crumbs.addActionListener(e -> Log.p("Back to " + crumbs.getSelectedItem()));

        SplitButton save = new SplitButton("Save");
        save.addActionListener(e -> Log.p("Save"));
        save.addMenuAction("Save as draft", e -> Log.p("Draft"));

        TypewriterLabel greeting = new TypewriterLabel();
        greeting.type("Almost done!");

        AnimatedNumber total = new AnimatedNumber();
        total.setPrefix("$");
        total.setDecimals(2);
        total.setValue(84.5);

        SlideToConfirm pay = new SlideToConfirm("Slide to pay");
        pay.addActionListener(e -> Confetti.burst(form));

        form.addAll(offline, crumbs, greeting, total, save, pay);
        form.show();
        // end::small-widgets[]
    }
}
