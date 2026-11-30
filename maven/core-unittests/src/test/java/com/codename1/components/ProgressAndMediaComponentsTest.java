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
import com.codename1.junit.UITestBase;

import static org.junit.jupiter.api.Assertions.*;

class ProgressAndMediaComponentsTest extends UITestBase {

    @FormTest
    void circularProgressClampsAndLabels() {
        CircularProgress p = new CircularProgress(150);
        assertEquals(100, p.getProgress());
        p.setProgress(-3);
        assertEquals(0, p.getProgress());
        p.setProgress(42);
        assertEquals("42%", p.getDisplayedText());
        p.setText("3 of 7");
        assertEquals("3 of 7", p.getDisplayedText());
        assertTrue(p.getPreferredW() > 0 && p.getPreferredH() > 0);
    }

    @FormTest
    void waveformFromPcmIsNormalised() {
        short[] pcm = new short[1000];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = (short) (i < 500 ? 1000 : 16000);
        }
        float[] levels = AudioWaveform.levelsFromPcm(pcm, 10);
        assertEquals(10, levels.length);
        float max = 0;
        for (float l : levels) {
            assertTrue(l >= 0 && l <= 1);
            max = Math.max(max, l);
        }
        assertEquals(1f, max, 0.001f);
        assertTrue(levels[0] < levels[9]);
    }

    @FormTest
    void waveformProgressClampsAndSeeks() {
        AudioWaveform w = new AudioWaveform(new float[] {0.2f, 0.5f, 1f});
        w.setProgress(2f);
        assertEquals(1f, w.getProgress(), 0.0001f);
        w.setWidth(300);
        w.setHeight(40);
        assertEquals(0f, w.progressAt(w.getAbsoluteX() - 50), 0.0001f);
        assertEquals(1f, w.progressAt(w.getAbsoluteX() + 1000), 0.0001f);
    }

    @FormTest
    void expandableTextToggles() {
        ExpandableText t = new ExpandableText("short", 2);
        assertFalse(t.isExpanded());
        String more = t.getLink().getText();
        t.setExpanded(true);
        assertTrue(t.isExpanded());
        assertNotEquals(more, t.getLink().getText());
        t.setMaxLines(0);
        assertTrue(t.getMaxLines() >= 1);
    }

    @FormTest
    void timelineKeepsSteps() {
        ActivityTimeline t = new ActivityTimeline()
                .addStep("Ordered", null, "9:00", ActivityTimeline.DONE)
                .addStep("Shipped", "On its way", null, ActivityTimeline.CURRENT)
                .addStep("Delivered", null, null, ActivityTimeline.PENDING);
        assertEquals(3, t.getStepCount());
        assertEquals(ActivityTimeline.CURRENT, t.getState(1));
        t.setState(1, ActivityTimeline.DONE);
        assertEquals(ActivityTimeline.DONE, t.getState(1));
        t.clearSteps();
        assertEquals(0, t.getStepCount());
    }

    @FormTest
    void horizontalTimelineLaysStepsOutInARow() {
        ActivityTimeline t = new ActivityTimeline(true)
                .addStep("Cart", null, null, ActivityTimeline.DONE)
                .addStep("Shipping", "Address and method", null, ActivityTimeline.CURRENT)
                .addStep("Payment", null, null, ActivityTimeline.PENDING);
        assertTrue(t.isHorizontal());
        assertFalse(new ActivityTimeline().isHorizontal());
        assertEquals(3, t.getStepCount());
        com.codename1.ui.Form f = new com.codename1.ui.Form("Steps", new com.codename1.ui.layouts.BorderLayout());
        f.add(com.codename1.ui.layouts.BorderLayout.NORTH, t);
        f.show();
        f.revalidate();
        com.codename1.ui.Component a = t.getComponentAt(0);
        com.codename1.ui.Component b = t.getComponentAt(1);
        com.codename1.ui.Component c = t.getComponentAt(2);
        assertEquals(a.getY(), b.getY());
        assertEquals(b.getY(), c.getY());
        assertTrue(a.getX() < b.getX() && b.getX() < c.getX());
        assertTrue(Math.abs(a.getWidth() - c.getWidth()) <= 1);
        // neighbouring columns abut, so the marker line segments meet
        assertEquals(a.getX() + a.getWidth(), b.getX());
        assertEquals(b.getX() + b.getWidth(), c.getX());
        t.clearSteps();
        t.addStep("Again", null, null, ActivityTimeline.CURRENT);
        assertEquals(1, t.getStepCount());
    }

    @FormTest
    void horizontalTimelineMirrorsInRtl() {
        ActivityTimeline t = new ActivityTimeline(true)
                .addStep("One", null, null, ActivityTimeline.DONE)
                .addStep("Two", null, null, ActivityTimeline.PENDING);
        com.codename1.ui.Form f = new com.codename1.ui.Form("Steps", new com.codename1.ui.layouts.BorderLayout());
        f.add(com.codename1.ui.layouts.BorderLayout.NORTH, t);
        f.show();
        t.setRTL(true);
        f.revalidate();
        // GridLayout puts the first step on the right in RTL, which is why
        // Marker.paint swaps its segments; this checks the layout half only.
        assertTrue(t.getComponentAt(0).getX() > t.getComponentAt(1).getX());
    }

    @FormTest
    void horizontalTimelineWrapsLongDetailWithoutClipping() {
        ActivityTimeline t = new ActivityTimeline(true)
                .addStep("Cart", "A long line of detail text that cannot possibly fit on one line of a narrow column", null, ActivityTimeline.DONE)
                .addStep("Shipping", null, null, ActivityTimeline.CURRENT)
                .addStep("Payment", null, null, ActivityTimeline.PENDING);
        com.codename1.ui.Form f = new com.codename1.ui.Form("Steps", new com.codename1.ui.layouts.BorderLayout());
        f.add(com.codename1.ui.layouts.BorderLayout.NORTH, t);
        f.show();
        f.revalidate();
        com.codename1.ui.Container column = (com.codename1.ui.Container) t.getComponentAt(0);
        com.codename1.ui.Container content = (com.codename1.ui.Container) ((com.codename1.ui.layouts.BorderLayout) column.getLayout()).getCenter();
        com.codename1.ui.Component detail = content.getComponentAt(1);
        assertTrue(detail.getY() + detail.getHeight() <= content.getHeight(), "detail clipped");
        assertTrue(column.getY() + column.getHeight() <= t.getHeight() - t.getStyle().getPaddingBottom() + 1, "column taller than timeline");
        assertTrue(detail.getHeight() >= detail.getPreferredH(), "detail shorter than its wrapped text");
        assertTrue(detail.getHeight() > 2 * new com.codename1.ui.Label("x").getPreferredH(), "detail did not wrap");
    }
}
