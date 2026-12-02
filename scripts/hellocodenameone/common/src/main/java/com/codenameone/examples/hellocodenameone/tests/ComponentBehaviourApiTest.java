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

import com.codename1.components.Confetti;
import com.codename1.components.IconMorph;
import com.codename1.components.SwipeDeck;
import com.codename1.components.ZoomContainer;
import com.codename1.ui.Component;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.Painter;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.table.DataGrid;
import com.codename1.ui.table.DefaultTableModel;

/// State behind the new components that a screenshot cannot hold, on the
/// device's own VM. `Confetti` is random and timed, so it is checked here
/// rather than captured: a burst installs itself as the glass pane and
/// `stop()` puts the old one back.
public class ComponentBehaviourApiTest extends BaseTest {

    private static final class Recorder implements SwipeDeck.SwipeListener {
        int direction;
        Component card;

        @Override
        public void cardSwiped(Component c, int d) {
            card = c;
            direction = d;
        }
    }

    @Override
    public boolean runTest() {
        try {
            confetti();
            deck();
            morphAndZoom();
            paging();
        } catch (Throwable t) {
            fail("component behaviour failed: " + t);
            return false;
        }
        done();
        return true;
    }

    private void confetti() {
        Form form = new Form("Confetti", BoxLayout.y());
        form.setWidth(400);
        form.setHeight(800);
        Painter before = form.getGlassPane();
        Confetti c = Confetti.burst(form, 40);
        assertEqual(40, c.getParticleCount(), "particle count");
        assertBool(!c.isFinished(), "running after burst");
        assertBool(form.getGlassPane() == c, "installed as the glass pane");
        c.stop();
        assertBool(c.isFinished(), "finished after stop");
        assertBool(form.getGlassPane() == before, "glass pane restored");
        assertBool(!c.animate(), "a stopped burst does not animate");
    }

    private void deck() {
        SwipeDeck deck = new SwipeDeck();
        Label a = new Label("A");
        deck.addCard(a);
        deck.addCard(new Label("B"));
        deck.addCard(new Label("C"));
        Recorder r = new Recorder();
        deck.setSwipeListener(r);
        assertEqual(3, deck.getCardCount(), "three cards");
        assertBool(deck.getTopCard() == a, "first card on top");
        assertBool(!deck.isUpEnabled(), "up swipe is off by default");
    }

    private void morphAndZoom() {
        IconMorph m = new IconMorph(FontImage.MATERIAL_PLAY_ARROW, FontImage.MATERIAL_PAUSE);
        assertBool(!m.isMorphed(), "starts on the first icon");
        m.setMorphed(true, false);
        assertBool(m.isMorphed(), "morphed without animation");
        m.setMorphed(false, false);
        assertBool(!m.isMorphed(), "back to the first icon");

        ZoomContainer z = new ZoomContainer(new Label("Zoom"));
        z.setMaxScale(3f);
        z.setScale(10f);
        assertEqual(3.0, z.getScale(), 0.0001, "scale clamped to the maximum");
        z.setScale(0.1f);
        assertEqual(z.getMinScale(), z.getScale(), 0.0001, "scale clamped to the minimum");
    }

    private void paging() {
        Object[][] rows = new Object[7][];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = new Object[]{"Row " + i};
        }
        DataGrid grid = new DataGrid(new DefaultTableModel(new String[]{"Name"}, rows));
        assertEqual(1, grid.getPageCount(), "unpaged grid is one page");
        grid.setPageSize(3);
        assertEqual(3, grid.getPageCount(), "seven rows in pages of three");
        grid.setPage(2);
        assertEqual(2, grid.getPage(), "last page");
    }
}
