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
import com.codename1.components.Confetti;
import com.codename1.components.IconMorph;
import com.codename1.components.SwipeDeck;
import com.codename1.components.ZoomContainer;
import com.codename1.ui.Button;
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
        Label bCard = new Label("B");
        deck.addCard(a);
        deck.addCard(bCard);
        deck.addCard(new Label("C"));
        Recorder r = new Recorder();
        deck.setSwipeListener(r);
        assertEqual(3, deck.getCardCount(), "three cards");
        assertBool(deck.getTopCard() == a, "first card on top");
        assertBool(!deck.isUpEnabled(), "up swipe is off by default");

        // Off screen there is no animation: the swipe completes at once and
        // the listener hears it with the card and the direction.
        deck.swipeRight();
        assertBool(!deck.isAnimating(), "swipe settled");
        assertEqual(SwipeDeck.RIGHT, r.direction, "listener told RIGHT");
        assertBool(r.card == a, "listener got the swiped card");
        assertEqual(2, deck.getCardCount(), "card removed from the deck");
        assertBool(deck.getTopCard() == bCard, "next card on top");
        deck.swipeLeft();
        assertEqual(SwipeDeck.LEFT, r.direction, "listener told LEFT");
        assertBool(r.card == bCard, "listener got the second card");
        assertBool(deck.undo(), "undo brings a card back");
        assertBool(deck.getTopCard() == bCard, "undone card on top again");
        assertEqual(2, deck.getCardCount(), "two cards after undo");

        // The release decision: past the threshold one way or the other.
        deck.setWidth(400);
        deck.setHeight(600);
        deck.setThreshold(0.25f);
        assertEqual(SwipeDeck.RIGHT, deck.directionFor(200, 0), "far right drag");
        assertEqual(SwipeDeck.LEFT, deck.directionFor(-200, 0), "far left drag");
        assertEqual(0, deck.directionFor(50, 0), "short drag springs back");
        assertEqual(0, deck.directionFor(0, -400), "up ignored while disabled");
        deck.setUpEnabled(true);
        assertEqual(SwipeDeck.UP, deck.directionFor(0, -400), "up drag once enabled");
    }

    private void morphAndZoom() {
        IconMorph m = new IconMorph(FontImage.MATERIAL_PLAY_ARROW, FontImage.MATERIAL_PAUSE);
        assertBool(!m.isMorphed(), "starts on the first icon");
        m.setMorphed(true, false);
        assertBool(m.isMorphed(), "morphed without animation");
        m.setMorphed(false, false);
        assertBool(!m.isMorphed(), "back to the first icon");
        // toggle() animates; off screen the animation settles at once.
        m.toggle();
        assertBool(m.isMorphed(), "toggle flips to the second icon");
        assertBool(!m.animate(), "toggle settled with no form to animate on");
        m.toggle();
        assertBool(!m.isMorphed(), "second toggle flips back");

        Button inner = new Button("Zoom");
        ZoomContainer z = new ZoomContainer(inner);
        z.setMaxScale(3f);
        z.setScale(10f);
        assertEqual(3.0, z.getScale(), 0.0001, "scale clamped to the maximum");
        z.setScale(0.1f);
        assertEqual(z.getMinScale(), z.getScale(), 0.0001, "scale clamped to the minimum");

        // Not zoomed, a tap reaches the content; zoomed, the container keeps it.
        z.setScale(1f);
        z.setX(0);
        z.setY(0);
        z.setWidth(200);
        z.setHeight(200);
        z.layoutContainer();
        assertBool(z.getComponentAt(100, 100) == inner, "unzoomed taps pass through to the content");
        z.setScale(2f);
        assertBool(z.getComponentAt(100, 100) == z, "zoomed taps go to the container");

        CircularSlider s = new CircularSlider(0, 100);
        // Default arc: 225 degrees round clockwise through 270 to -45.
        assertEqual(0, s.valueAtAngle(225), "start of the arc is the minimum");
        assertEqual(100, s.valueAtAngle(-45), "end of the arc is the maximum");
        assertEqual(50, s.valueAtAngle(90), "top of the dial is the middle");
        // In the gap at the bottom: snap to the nearer end, across the seam.
        assertEqual(0, s.valueAtAngle(260), "gap near the start snaps to the minimum");
        assertEqual(100, s.valueAtAngle(290), "gap near the end snaps to the maximum");
        for (int v = 0; v <= 100; v += 25) {
            assertEqual(v, s.valueAtAngle(s.angleForValue(v)), "angle round trip " + v);
        }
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
