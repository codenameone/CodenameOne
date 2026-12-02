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

import com.codename1.components.IconMorph;
import com.codename1.components.ImageViewer;
import com.codename1.components.SwipeDeck;
import com.codename1.components.ZoomContainer;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.table.DataGrid;
import com.codename1.ui.table.DefaultTableModel;

/// The gesture driven components at rest, in light and dark: a `SwipeDeck`
/// with two cards behind the top one, a `ZoomContainer` at twice the size, an
/// `ImageViewer` in crop mode with a square crop, `IconMorph` in both of its states and a
/// `DataGrid` on its second page. Nothing animates: every state is set
/// without animation before the form shows.
public class GestureComponentsScreenshotTest extends DualAppearanceBaseTest {
    // cn1ss-skip: watchos -- captures nothing on these ports (the guard below);
    // scripts/ci/cn1ss-golden-plan.py expects a golden everywhere else.
    @Override
    public boolean runTest() {
        if (CN.isWatch()) {
            System.out.println("CN1SS:INFO:test=GestureComponents status=SKIPPED reason=phone-layout-on-watch");
            skipAppearances();
            return true;
        }
        return super.runTest();
    }

    @Override
    protected String baseName() {
        return "GestureComponents";
    }

    @Override
    protected Layout newLayout() {
        return new BorderLayout();
    }

    /// A striped test card, drawn the same on every port.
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

    @Override
    protected void populate(Form form, String suffix) {
        SwipeDeck deck = new SwipeDeck();
        String[] cards = {"Lisbon", "Porto", "Faro"};
        for (int i = 0; i < cards.length; i++) {
            Label card = new Label(cards[i]);
            card.getAllStyles().setBgColor(0x3b82f6 + i * 0x101010);
            card.getAllStyles().setBgTransparency(255);
            card.getAllStyles().setFgColor(0xffffff);
            card.getAllStyles().setAlignment(Label.CENTER);
            deck.addCard(card);
        }
        deck.setPreferredH(CN.convertToPixels(18));

        ZoomContainer zoom = new ZoomContainer(new Label(pattern(320, 160)));
        zoom.setScale(2f);
        zoom.setPreferredH(CN.convertToPixels(18));

        ImageViewer cropper = new ImageViewer(pattern(400, 240));
        cropper.setCropMode(true);
        cropper.setCropAspectRatio(1f);
        cropper.setPreferredH(CN.convertToPixels(18));

        IconMorph play = new IconMorph(FontImage.MATERIAL_PLAY_ARROW, FontImage.MATERIAL_PAUSE);
        IconMorph pause = new IconMorph(FontImage.MATERIAL_PLAY_ARROW, FontImage.MATERIAL_PAUSE);
        pause.setMorphed(true, false);
        IconMorph back = new IconMorph(FontImage.MATERIAL_MENU, FontImage.MATERIAL_ARROW_BACK);
        back.setMorphed(true, false);
        Container morphs = FlowLayout.encloseIn(play, pause, back);

        Object[][] rows = new Object[9][];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = new Object[]{"Order " + (i + 1), Integer.valueOf((i + 1) * 15)};
        }
        DataGrid grid = new DataGrid(new DefaultTableModel(new String[]{"Order", "Amount"}, rows));
        grid.setPageSize(3);
        grid.setPage(1);

        Container top = GridLayout.encloseIn(2, deck, zoom);
        Container body = BoxLayout.encloseY(top, cropper, morphs, grid);
        body.setScrollableY(true);
        body.setScrollVisible(false);
        form.add(BorderLayout.CENTER, body);
    }
}
