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

import com.codename1.components.AnimatedNumber;
import com.codename1.components.Avatar;
import com.codename1.components.AvatarGroup;
import com.codename1.components.Banner;
import com.codename1.components.Breadcrumbs;
import com.codename1.components.Paginator;
import com.codename1.components.SpanLabel;
import com.codename1.components.SplitButton;
import com.codename1.components.TypewriterLabel;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.Layout;

/// Display and navigation components: initials `Avatar`s and an `AvatarGroup`
/// with an overflow count, `Breadcrumbs`, a `Paginator`, a `Banner`, a
/// `SplitButton`, an auto-linked `SpanLabel`, and an `AnimatedNumber` and a
/// `TypewriterLabel` already at their final state, in light and dark.
public class DisplayComponentsScreenshotTest extends DualAppearanceBaseTest {
    // cn1ss-skip: watchos -- captures nothing on these ports (the guard below);
    // scripts/ci/cn1ss-golden-plan.py expects a golden everywhere else.
    @Override
    public boolean runTest() {
        if (CN.isWatch()) {
            System.out.println("CN1SS:INFO:test=DisplayComponents status=SKIPPED reason=phone-layout-on-watch");
            skipAppearances();
            return true;
        }
        return super.runTest();
    }

    @Override
    protected String baseName() {
        return "DisplayComponents";
    }

    @Override
    protected Layout newLayout() {
        return new BorderLayout();
    }

    @Override
    protected void populate(Form form, String suffix) {
        Avatar dana = new Avatar("Dana Levi", null);
        dana.setStatusColor(0x22c55e);
        Avatar omar = new Avatar("Omar Haddad", null);
        AvatarGroup team = new AvatarGroup(3);
        String[] names = {"Ana Ruiz", "Ben Cole", "Chen Wei", "Dev Patel", "Eli Shaw"};
        for (int i = 0; i < names.length; i++) {
            team.addAvatar(new Avatar(names[i], null));
        }
        Container people = FlowLayout.encloseIn(dana, omar, team);

        Breadcrumbs crumbs = new Breadcrumbs("Home", "Settings", "Privacy");
        Paginator pages = new Paginator(12);
        pages.setPage(4);
        Banner banner = new Banner("Your trial ends in three days.");
        banner.setDismissible(true);
        SplitButton save = new SplitButton("Save");
        save.addMenuAction("Save as draft", null);

        SpanLabel about = new SpanLabel("Mail help@example.com or visit https://www.codenameone.com");
        about.setAutoLink(true);

        AnimatedNumber total = new AnimatedNumber();
        total.setPrefix("$");
        total.setValueNow(1280);
        TypewriterLabel typed = new TypewriterLabel();
        typed.type("Welcome back");
        typed.skip();

        Container body = BoxLayout.encloseY(people, crumbs, pages, banner, save, about, total, typed);
        body.setScrollableY(true);
        body.setScrollVisible(false);
        form.add(BorderLayout.CENTER, body);
    }
}
