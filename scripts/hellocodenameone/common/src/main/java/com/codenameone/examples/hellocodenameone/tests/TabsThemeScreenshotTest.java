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

import com.codename1.ui.CN;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.Tabs;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.Layout;

public class TabsThemeScreenshotTest extends DualAppearanceBaseTest {
    // cn1ss-skip: watchos -- captures nothing on these ports (the guard below);
    // scripts/ci/cn1ss-golden-plan.py expects a golden everywhere else.
    // A tab bar is not a watch UI; the glass tab bar collapses its labels into
    // one spot on the round watch layout, which no watch app would ship.
    @Override
    public boolean runTest() {
        if (CN.isWatch()) {
            System.out.println("CN1SS:INFO:test=TabsThemeScreenshotTest status=SKIPPED reason=tabs-on-watch");
            skipAppearances();
            return true;
        }
        return super.runTest();
    }

    @Override
    protected String baseName() {
        return "TabsTheme";
    }

    @Override
    protected Layout newLayout() {
        return new BorderLayout();
    }

    @Override
    protected boolean useTexturedBackdrop() {
        // iOS liquid-glass Tabs group approximates frosted-glass with a
        // semi-opaque fill; paint against a colourful backdrop so the
        // translucency (once real backdrop-filter lands) is visible.
        return true;
    }

    @Override
    protected void populate(Form form, String suffix) {
        Tabs tabs = new Tabs();
        Container first = new Container(new BorderLayout());
        first.add(BorderLayout.CENTER, new Label("First tab content"));
        Container second = new Container(new BorderLayout());
        second.add(BorderLayout.CENTER, new Button("Second tab button"));
        Container third = new Container(new BorderLayout());
        third.add(BorderLayout.CENTER, new Label("Third tab content"));

        tabs.addTab("Home", FontImage.MATERIAL_HOME, 8, first);
        tabs.addTab("Search", FontImage.MATERIAL_SEARCH, 8, second);
        tabs.addTab("Info", FontImage.MATERIAL_INFO, 8, third);
        tabs.setSelectedIndex(0);

        form.add(BorderLayout.CENTER, tabs);
    }
}
