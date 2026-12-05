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

import com.codename1.components.SpanLabel;
import com.codename1.components.RatingBar;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.Sheet;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.util.UITimer;

/**
 * Screenshot coverage for the {@code com.codename1.appreview} fallback rating
 * widget -- the bottom {@link Sheet} that {@code AppReview} shows when the
 * platform has no native review prompt.
 *
 * <p>The native store review widgets ({@code SKStoreReviewController} on iOS,
 * the Play In-App Review API on Android) are OS-drawn, throttled overlays that
 * live outside Codename One's {@code Display.screenshot()} pipeline, so they
 * can't be captured here. This test therefore exercises the Codename One drawn
 * fallback sheet, which is what renders on the simulator, desktop and the web
 * target. It builds the same sheet content as the real {@code RatingDialog}
 * (the {@link RatingBar} star control) and shows a genuine
 * {@code Sheet.show()} -- following the {@link SheetScreenshotTest} pattern --
 * so the capture includes the actual sheet chrome.</p>
 */
public class AppReviewDialogScreenshotTest extends BaseTest {
    private static final int MAX_STARS = 5;

    private Sheet sheet;

    @Override
    public boolean runTest() {
        Form form = createForm("App Review", new BorderLayout(), "AppReviewDialog");
        form.add(BorderLayout.CENTER, new Label("Rating sheet"));
        sheet = buildRatingSheet();
        form.show();
        return true;
    }

    @Override
    protected void registerReadyCallback(Form parent, Runnable run) {
        sheet.show();
        UITimer.timer(1500, false, parent, run);
    }

    private Sheet buildRatingSheet() {
        Sheet ratingSheet = new Sheet(null, "Enjoying HelloCodenameOne?");
        Container content = ratingSheet.getContentPane();
        content.setLayout(BoxLayout.y());

        SpanLabel prompt = new SpanLabel("Tap a star to rate your experience.");
        prompt.setUIID("DialogBody");
        content.add(prompt);

        RatingBar stars = new RatingBar(MAX_STARS);
        stars.setStep(1f);
        stars.setValue(0f);
        content.add(stars);

        Button never = new Button("Don't ask again");
        never.setUIID("DialogCommandText");
        content.add(never);
        return ratingSheet;
    }
}
