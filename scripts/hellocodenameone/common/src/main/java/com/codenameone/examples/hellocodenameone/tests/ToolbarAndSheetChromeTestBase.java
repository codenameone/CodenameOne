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

import com.codename1.components.ActionSheet;
import com.codename1.components.ScaleImageLabel;
import com.codename1.components.SpanLabel;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.Sheet;
import com.codename1.ui.Toolbar;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.util.UITimer;

/// The new toolbar and sheet chrome, one capture per mode:
///
/// - `ToolbarLargeTitle`: a large title at rest, with an `ActionSheet` open
///   over the bottom of the form.
/// - `ToolbarCollapsingHeader`: a collapsing header with the content scrolled
///   past it, so the bar title has faded in.
/// - `HalfDetentSheet`: a sheet with two detents resting on the half height one.
///
/// Each capture waits for the sheet and scroll animations to settle.
public abstract class ToolbarAndSheetChromeTestBase extends BaseTest {
    static final int LARGE_TITLE = 0;
    static final int COLLAPSING_HEADER = 1;
    static final int SHEET_DETENT = 2;

    private static final String[] NAMES = {"ToolbarLargeTitle", "ToolbarCollapsingHeader", "HalfDetentSheet"};

    private final int mode;

    ToolbarAndSheetChromeTestBase(int mode) {
        this.mode = mode;
    }

    // cn1ss-skip: watchos -- captures nothing on these ports (the guard below);
    // scripts/ci/cn1ss-golden-plan.py expects a golden everywhere else.
    @Override
    public boolean runTest() {
        if (CN.isWatch()) {
            System.out.println("CN1SS:INFO:test=" + NAMES[mode] + " status=SKIPPED reason=phone-layout-on-watch");
            done();
            return true;
        }
        Form form = createForm(mode == COLLAPSING_HEADER ? "Lisbon" : "Inbox", BoxLayout.y(), NAMES[mode]);
        Toolbar tb = form.getToolbar();
        if (tb == null) {
            tb = new Toolbar();
            form.setToolbar(tb);
        }
        tb.setTitle(form.getTitle());
        if (mode == COLLAPSING_HEADER) {
            Image cover = Image.createImage(1200, 600, 0xff3f6e8c);
            tb.setCollapsingHeader(new ScaleImageLabel(cover));
        } else {
            tb.setLargeTitle(true);
        }
        for (int i = 0; i < 30; i++) {
            form.add(new Label("Message " + (i + 1)));
        }
        form.getContentPane().setSmoothScrolling(false);
        form.show();
        return true;
    }

    @Override
    protected void registerReadyCallback(Form parent, Runnable run) {
        if (mode == LARGE_TITLE) {
            ActionSheet sheet = new ActionSheet("Message");
            sheet.addAction("Reply", null);
            sheet.addAction("Forward", null);
            sheet.addDestructiveAction("Delete", null);
            sheet.show();
        } else if (mode == SHEET_DETENT) {
            Sheet sheet = new Sheet(null, "Directions");
            Container content = sheet.getContentPane();
            content.setLayout(BoxLayout.y());
            content.add(new SpanLabel("Head north on Main St for 300 meters."));
            content.add(new SpanLabel("Turn right onto Harbor Rd."));
            sheet.setDetents(0.5f, 1f);
            sheet.show();
        } else {
            Container c = parent.getContentPane();
            c.scrollRectToVisible(0, CN.convertToPixels(60), c.getWidth(), c.getHeight(), c);
        }
        // Android misses some images when the time is lower.
        UITimer.timer(1500, false, parent, run);
    }
}
