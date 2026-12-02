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
package com.codename1.components;

import com.codename1.junit.FormTest;
import com.codename1.ui.TextField;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Component;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Phase1cGestureComponentsTest extends UITestBase {

    private static Form showCentered(Component c) {
        Form f = new Form(new BorderLayout());
        f.add(BorderLayout.CENTER, c);
        f.show();
        f.revalidate();
        return f;
    }

    @FormTest
    void swipeDeckDismissesUndoesAndSpringsBack() {
        SwipeDeck deck = new SwipeDeck();
        Label a = new Label("A");
        Label b = new Label("B");
        Label c = new Label("C");
        Label d = new Label("D");
        deck.addCard(a);
        deck.addCard(b);
        deck.addCard(c);
        deck.addCard(d);
        assertEquals(3, deck.getComponentCount(), "only the top three cards are children");
        showCentered(deck);
        final List<Integer> dirs = new ArrayList<Integer>();
        final List<Component> gone = new ArrayList<Component>();
        deck.setSwipeListener((card, direction) -> {
            gone.add(card);
            dirs.add(direction);
        });
        assertSame(a, deck.getTopCard());
        assertTrue(b.getWidth() < a.getWidth(), "the card behind is drawn smaller");

        int x = deck.getAbsoluteX() + deck.getWidth() / 2;
        int y = deck.getAbsoluteY() + deck.getHeight() / 2;
        // a short drag springs back
        deck.pointerPressed(x, y);
        deck.pointerDragged(x + 5, y);
        deck.pointerReleased(x + 5, y);
        deck.finishAnimation();
        assertSame(a, deck.getTopCard());
        assertTrue(dirs.isEmpty());

        // a long drag to the right dismisses
        deck.pointerPressed(x, y);
        deck.pointerDragged(x + deck.getWidth() / 2, y);
        assertTrue(deck.tilt() > 0f, "the card tilts with the drag");
        deck.pointerReleased(x + deck.getWidth() / 2, y);
        deck.finishAnimation();
        assertSame(b, deck.getTopCard());
        assertEquals(Integer.valueOf(SwipeDeck.RIGHT), dirs.get(0));
        assertSame(a, gone.get(0));

        deck.swipeLeft();
        deck.finishAnimation();
        assertEquals(Integer.valueOf(SwipeDeck.LEFT), dirs.get(1));
        assertEquals(2, deck.getCardCount());

        assertTrue(deck.undo());
        assertSame(b, deck.getTopCard());
        assertEquals(3, deck.getCardCount());

        assertEquals(0, deck.directionFor(0, -deck.getHeight()), "up is off by default");
        deck.setUpEnabled(true);
        assertEquals(SwipeDeck.UP, deck.directionFor(0, -deck.getHeight()));
        assertEquals(SwipeDeck.LEFT, deck.directionFor(-deck.getWidth(), 0));
    }

    @FormTest
    void zoomContainerPinchPanAndDoubleTap() {
        Label content = new Label("Zoom me");
        ZoomContainer z = new ZoomContainer(content);
        z.setMaxScale(4f);
        showCentered(z);
        assertSame(content, z.getComponentAt(z.getAbsoluteX() + 5, z.getAbsoluteY() + 5),
                "unzoomed, the content gets its own pointer events");
        z.setScale(10f);
        assertEquals(4f, z.getScale(), 0.0001f, "clamped to the maximum");
        z.setScale(0.1f);
        assertEquals(1f, z.getScale(), 0.0001f, "clamped to the minimum");

        assertTrue(z.pinch(2f));
        assertEquals(2f, z.getScale(), 0.0001f);
        z.pinch(3f);
        assertEquals(3f, z.getScale(), 0.0001f, "pinch scales from where it started");
        z.pinchReleased(0, 0);
        // zoomed around the center: the center of the content stays at the center
        assertEquals(-z.getWidth(), z.getPanX(), 1f);

        int x = z.getAbsoluteX() + z.getWidth() / 2;
        int y = z.getAbsoluteY() + z.getHeight() / 2;
        z.pointerPressed(x, y);
        z.pointerDragged(x + 10000, y + 10000);
        z.pointerReleased(x + 10000, y + 10000);
        assertEquals(0f, z.getPanX(), 0.001f, "panning stops at the edge");
        assertEquals(0f, z.getPanY(), 0.001f);

        z.pointerPressed(x, y);
        z.pointerReleased(x, y);
        z.pointerPressed(x, y);
        z.pointerReleased(x, y);
        assertEquals(1f, z.getScale(), 0.0001f, "a double tap while zoomed zooms out");
        z.pointerPressed(x, y);
        z.pointerReleased(x, y);
        z.pointerPressed(x, y);
        z.pointerReleased(x, y);
        assertEquals(2f, z.getScale(), 0.0001f, "a double tap zooms in");
    }

    @FormTest
    void imageViewerCropModeBoundsAspectAndCrop() {
        Image img = Image.createImage(200, 100, 0xffff0000);
        ImageViewer cropper = cropper(img);
        showCentered(cropper);
        cropper.setCropBounds(20, 10, 50, 40);
        Rectangle r = cropper.getCropBounds();
        assertEquals(20, r.getX(), 1);
        assertEquals(50, r.getWidth(), 1);
        Image out = cropper.getCroppedImage();
        assertEquals(r.getWidth(), out.getWidth());
        assertEquals(r.getHeight(), out.getHeight());

        cropper.setCropAspectRatio(1f);
        r = cropper.getCropBounds();
        assertEquals(r.getWidth(), r.getHeight(), 1, "the aspect ratio squares the rectangle");

        // drag inside the rectangle moves it
        float s = cropper.getCropImageScale();
        Rectangle before = cropper.getCropBounds();
        int px = cropper.getAbsoluteX() + Math.round((before.getX() + before.getWidth() / 2f) * s
                + (cropper.getWidth() - img.getWidth() * s) / 2f);
        int py = cropper.getAbsoluteY() + Math.round((before.getY() + before.getHeight() / 2f) * s
                + (cropper.getHeight() - img.getHeight() * s) / 2f);
        cropper.pointerPressed(px, py);
        cropper.pointerDragged(px + Math.round(10 * s), py);
        cropper.pointerReleased(px + Math.round(10 * s), py);
        assertEquals(before.getX() + 10, cropper.getCropBounds().getX(), 1);
        assertEquals(before.getWidth(), cropper.getCropBounds().getWidth(), 1);

        cropper.setCropImageScale(s * 2);
        assertEquals(s * 2, cropper.getCropImageScale(), 0.001f);
        cropper.setCropCircle(true);
        Image round = cropper.getCroppedImage();
        assertTrue(round.getWidth() > 0);
        assertNotNull(cropper.getAccessibilityText());
    }

    @FormTest
    void circularSliderAnglesKeysAndPointer() {
        CircularSlider c = new CircularSlider(0, 100);
        assertEquals(225.0, c.angleForValue(0), 0.001);
        assertEquals(-45.0, c.angleForValue(100), 0.001);
        assertEquals(50, c.valueAtAngle(90), "the top of the default arc is the middle");
        assertEquals(0, c.valueAtAngle(250), "past the start snaps to the start");
        assertEquals(100, c.valueAtAngle(-60), "past the end snaps to the end");
        c.setStep(10);
        assertEquals(30, c.valueAtAngle(225 - 270 * 0.31));
        c.setStep(1);

        showCentered(c);
        final int[] fired = {0};
        c.addActionListener(e -> fired[0]++);
        int cx = c.getAbsoluteX() + c.getWidth() / 2;
        int cy = c.getAbsoluteY() + c.getHeight() / 2;
        c.pointerPressed(cx, cy - 40);
        assertEquals(50, c.getValue(), "pressing above the center picks the middle");
        assertEquals(1, fired[0]);
        c.pointerDragged(cx + 40, cy);
        assertEquals(83, c.getValue(), 1, "three o clock is 225 of 270 degrees along");
        c.setValue(500);
        assertEquals(100, c.getValue());
        assertEquals("100 of 0 to 100", c.getAccessibilityText());
        c.setEditable(false);
        c.pointerPressed(cx - 40, cy);
        assertEquals(100, c.getValue());
    }

    @FormTest
    void zoomContainerPinchKeepsTheMidpointAndTakesPointerOnlyWhileZoomed() {
        Label content = new Label("Zoom me");
        ZoomContainer z = new ZoomContainer(content);
        z.setMaxScale(4f);
        showCentered(z);
        int ax = z.getAbsoluteX();
        int ay = z.getAbsoluteY();
        // fingers around (10, 10) inside the container, near its top left corner
        z.pinch(new int[]{ax + 5, ax + 15}, new int[]{ay + 5, ay + 15});
        z.pinch(2f);
        z.pinchReleased(0, 0);
        // the point under the fingers stays put: pan = f - f * 2 = -10
        assertEquals(-10f, z.getPanX(), 0.5f);
        assertEquals(-10f, z.getPanY(), 0.5f);
        assertSame(z, z.getComponentAt(ax + 5, ay + 5), "zoomed, the container takes the pointer");
        assertTrue(z.isStickyDrag());
        z.setMinScale(0.5f);
        z.setScale(0.75f);
        assertFalse(z.isStickyDrag(), "content smaller than the view cannot pan, so drags are not held");
    }

    @FormTest
    void circularSliderDragAcrossTheSeamPinsToTheEnd() {
        CircularSlider c = new CircularSlider(0, 100);
        c.setArc(90, -360);
        c.setValue(98);
        assertEquals(100, c.dragTarget(2), "crossing the seam near max pins to max");
        c.setValue(3);
        assertEquals(0, c.dragTarget(97), "crossing the seam near min pins to min");
        assertEquals(40, c.dragTarget(40), "an ordinary move is kept");
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() {
                new CircularSlider(5, 5);
            }
        });
    }

    @FormTest
    void imageViewerCropModeKeepsTheCropAcrossAResize() {
        Image img = Image.createImage(200, 100, 0xffff0000);
        ImageViewer cropper = cropper(img);
        Form f = showCentered(cropper);
        cropper.setCropBounds(20, 10, 50, 40);
        Rectangle before = cropper.getCropBounds();
        cropper.setWidth(cropper.getWidth() / 2);
        cropper.setHeight(cropper.getHeight() / 2 + 7);
        Rectangle after = cropper.getCropBounds();
        assertEquals(before.getX(), after.getX(), 1);
        assertEquals(before.getY(), after.getY(), 1);
        assertEquals(before.getWidth(), after.getWidth(), 1);
        assertEquals(before.getHeight(), after.getHeight(), 1);
        assertNotNull(f);
    }

    @FormTest
    void countryPickerTakesASubsetOfLabels() {
        CountryPicker p = new CountryPicker("Country");
        String fr = CountryPicker.getCountryLabel("FR");
        String de = CountryPicker.getCountryLabel("de");
        p.setOptions(fr, de, "Elsewhere");
        assertEquals(3, p.getOptions().length);
        p.setSelectedCountryCode("DE");
        assertEquals("DE", p.getSelectedCountryCode());
        p.setSelectedCountryCode("US");
        assertNull(p.getSelected(), "a country not shown cannot be selected");
        p.setSelected("Elsewhere");
        assertNull(p.getSelectedCountryCode(), "an unknown label has no code");
        String[] mine = {fr};
        p.setOptions(mine);
        mine[0] = "changed";
        assertEquals(fr, p.getOptions()[0], "the options are copied");
    }

    @FormTest
    void phoneFieldKeepsTheNumberWithoutASpace() {
        final List<com.codename1.ui.events.ActionListener> bound = new ArrayList<com.codename1.ui.events.ActionListener>();
        CountryPicker p = new CountryPicker("Country") {
            @Override
            public void addActionListener(com.codename1.ui.events.ActionListener l) {
                bound.add(l);
            }
        };
        TextField phone = new TextField("+441234567890");
        p.bindPhoneField(phone);
        assertEquals(1, bound.size());
        p.setSelectedCountryCode("FR");
        bound.get(0).actionPerformed(new com.codename1.ui.events.ActionEvent(p));
        assertEquals("+33 1234567890", phone.getText());
        phone.setText("+44 7700 900");
        bound.get(0).actionPerformed(new com.codename1.ui.events.ActionEvent(p));
        assertEquals("+33 7700 900", phone.getText());
    }

    @FormTest
    void imageViewerCropModeNeedsAnImageAndSurvivesEmptyImage() {
        assertThrows(IllegalStateException.class, () -> new ImageViewer().setCropMode(true));
        ImageViewer c = new ImageViewer(Image.createImage(10, 10, 0));
        assertThrows(IllegalStateException.class, () -> c.getCropBounds());
        ImageViewer empty = cropper(new Image(null) {
            @Override
            public int getWidth() {
                return 0;
            }

            @Override
            public int getHeight() {
                return 0;
            }
        });
        empty.setCropImageScale(1f);
        assertFalse(Float.isInfinite(empty.getCropImageScale()));
    }

    @FormTest
    void avatarRingStaysInsideTheBounds() {
        Avatar a = new Avatar("Ada", null);
        a.setRingColor(0xff0000);
        a.getAllStyles().setPadding(0, 0, 0, 0);
        a.setX(0);
        a.setY(0);
        a.setWidth(32);
        a.setHeight(32);
        implementation.setRecordDrawCalls(true);
        List<Object[]> drawn;
        try {
            a.paint(Image.createImage(32, 32).getGraphics());
            drawn = new ArrayList<Object[]>(implementation.getDrawCalls());
        } finally {
            implementation.setRecordDrawCalls(false);
        }
        int arcs = 0;
        for (Object[] call : drawn) {
            if ("fillArc".equals(call[0])) {
                arcs++;
                assertTrue((Integer) call[1] >= 0 && (Integer) call[2] >= 0, "arc starts inside");
                assertTrue((Integer) call[1] + (Integer) call[3] <= 32, "arc ends inside");
                assertTrue((Integer) call[2] + (Integer) call[4] <= 32, "arc ends inside");
            }
        }
        assertTrue(arcs >= 2, "ring and face drawn");
    }

    @FormTest
    void searchablePickerCopiesConstructorOptions() {
        String[] mine = {"USD", "EUR"};
        SearchablePicker p = new SearchablePicker("Currency", mine);
        mine[0] = "changed";
        assertEquals("USD", p.getOptions()[0]);
    }

    private static ImageViewer cropper(Image img) {
        ImageViewer v = new ImageViewer(img);
        v.setCropMode(true);
        return v;
    }

}
