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
package com.codename1.ui.layouts;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.DevicePosture;
import com.codename1.ui.FoldState;
import com.codename1.ui.Label;
import com.codename1.ui.geom.Rectangle;

import static org.junit.jupiter.api.Assertions.*;

class FoldLayoutTest extends UITestBase {
    static final FoldState BOOK = new FoldState(DevicePosture.POSTURE_HALF_OPENED,
            DevicePosture.FOLD_ORIENTATION_VERTICAL, true, new Rectangle(190, 0, 20, 300));
    static final FoldState TABLE_TOP = new FoldState(DevicePosture.POSTURE_HALF_OPENED,
            DevicePosture.FOLD_ORIENTATION_HORIZONTAL, true, new Rectangle(0, 140, 400, 20));

    static Label pane(String name) {
        Label l = new Label(name);
        l.getAllStyles().setMargin(0, 0, 0, 0);
        l.getAllStyles().setPadding(0, 0, 0, 0);
        return l;
    }

    static Container host(Layout layout) {
        Container c = new Container(layout);
        c.getAllStyles().setPadding(0, 0, 0, 0);
        c.getAllStyles().setMargin(0, 0, 0, 0);
        c.setWidth(400);
        c.setHeight(300);
        return c;
    }

    private static void assertBounds(Component c, int x, int y, int w, int h) {
        assertEquals(x, c.getX(), "x");
        assertEquals(y, c.getY(), "y");
        assertEquals(w, c.getWidth(), "width");
        assertEquals(h, c.getHeight(), "height");
    }

    @FormTest
    void verticalFoldPutsOnePaneOnEachSideOfTheHinge() {
        FoldLayout fl = new FoldLayout();
        fl.setFoldState(BOOK);
        Container c = host(fl);
        Label p = pane("p");
        Label s = pane("s");
        c.add(FoldLayout.PRIMARY, p).add(FoldLayout.SECONDARY, s);
        c.layoutContainer();
        assertBounds(p, 0, 0, 190, 300);
        assertBounds(s, 210, 0, 190, 300);
    }

    @FormTest
    void horizontalFoldPutsPrimaryAboveTheHinge() {
        FoldLayout fl = new FoldLayout();
        fl.setFoldState(TABLE_TOP);
        Container c = host(fl);
        Label p = pane("p");
        Label s = pane("s");
        c.add(FoldLayout.PRIMARY, p).add(FoldLayout.SECONDARY, s);
        c.layoutContainer();
        assertBounds(p, 0, 0, 400, 140);
        assertBounds(s, 0, 160, 400, 140);
    }

    @FormTest
    void withoutAFoldThePrimaryPaneFillsAndTheSecondaryCollapses() {
        FoldLayout fl = new FoldLayout();
        fl.setFoldState(FoldState.NONE);
        Container c = host(fl);
        Label p = pane("p");
        Label s = pane("s");
        c.add(FoldLayout.PRIMARY, p).add(FoldLayout.SECONDARY, s);
        c.layoutContainer();
        assertBounds(p, 0, 0, 400, 300);
        assertEquals(400, s.getX());
        assertEquals(0, s.getWidth());
    }

    @FormTest
    void splitFallbackDividesByTheRatio() {
        FoldLayout fl = new FoldLayout(FoldLayout.FALLBACK_SPLIT);
        fl.setSplitRatio(0.25f);
        fl.setFoldState(FoldState.NONE);
        Container c = host(fl);
        Label p = pane("p");
        Label s = pane("s");
        c.add(FoldLayout.PRIMARY, p).add(FoldLayout.SECONDARY, s);
        c.layoutContainer();
        assertBounds(p, 0, 0, 100, 300);
        assertBounds(s, 100, 0, 300, 300);
    }

    @FormTest
    void stackFallbackGivesPrimaryItsPreferredHeight() {
        FoldLayout fl = new FoldLayout(FoldLayout.FALLBACK_STACK);
        fl.setFoldState(FoldState.NONE);
        Container c = host(fl);
        Label p = pane("p");
        Label s = pane("s");
        c.add(FoldLayout.PRIMARY, p).add(FoldLayout.SECONDARY, s);
        c.layoutContainer();
        int ph = p.getPreferredH();
        assertBounds(p, 0, 0, 400, ph);
        assertBounds(s, 0, ph, 400, 300 - ph);
    }

    @FormTest
    void addingASecondPrimaryReplacesTheFirstWithoutRemovingIt() {
        FoldLayout fl = new FoldLayout();
        fl.setFoldState(FoldState.NONE);
        Container c = host(fl);
        Label first = pane("a");
        Label second = pane("b");
        c.add(FoldLayout.PRIMARY, first);
        c.add(FoldLayout.PRIMARY, second);
        assertSame(second, fl.getPrimary());
        assertSame(c, first.getParent());
        c.layoutContainer();
        assertEquals(0, first.getWidth());
        assertEquals(400, second.getWidth());
    }

    @FormTest
    void switchingABorderLayoutContainerKeepsEveryChild() {
        Container c = host(new BorderLayout());
        Label north = pane("n");
        Label center = pane("c");
        Label south = pane("s");
        c.add(BorderLayout.NORTH, north).add(BorderLayout.CENTER, center).add(BorderLayout.SOUTH, south);
        FoldLayout fl = new FoldLayout();
        fl.setFoldState(BOOK);
        c.setLayout(fl);
        assertEquals(3, c.getComponentCount());
        assertSame(north, fl.getPrimary());
        assertSame(center, fl.getSecondary());
    }

    @FormTest
    void collapsedSecondaryKeepsItsVisibilityAndComesBackWhenTheDeviceOpens() {
        FoldLayout fl = new FoldLayout();
        fl.setFoldState(FoldState.NONE);
        Container c = host(fl);
        Label p = pane("p");
        Label s = pane("s");
        c.add(FoldLayout.PRIMARY, p).add(FoldLayout.SECONDARY, s);
        c.layoutContainer();
        assertTrue(s.isVisible());
        assertEquals(0, s.getWidth());
        fl.setFoldState(BOOK);
        c.setShouldCalcPreferredSize(true);
        c.layoutContainer();
        assertTrue(s.isVisible());
        assertEquals(190, s.getWidth());
    }

    @FormTest
    void foldLayoutsAnimateByDefaultAndPlainLayoutsIgnoreFolds() {
        assertEquals(Layout.FOLD_ANIMATE, new FoldLayout().getFoldBehavior());
        assertEquals(Layout.FOLD_ANIMATE, new FoldAvoidingLayout(new FlowLayout()).getFoldBehavior());
        assertEquals(Layout.FOLD_IGNORE, new BorderLayout().getFoldBehavior());
        assertEquals(Layout.FOLD_IGNORE, BoxLayout.y().getFoldBehavior());
    }

    @FormTest
    void avoidingLayoutSplitsAnEvenGridAroundAVerticalHinge() {
        FoldAvoidingLayout l = new FoldAvoidingLayout(new GridLayout(1, 2));
        l.setFoldState(BOOK);
        Container c = host(l);
        Label a = pane("a");
        Label b = pane("b");
        c.add(a).add(b);
        c.layoutContainer();
        assertBounds(a, 0, 0, 190, 300);
        assertBounds(b, 210, 0, 190, 300);
    }

    @FormTest
    void avoidingLayoutSplitsRowsAroundAHorizontalHinge() {
        FoldAvoidingLayout l = new FoldAvoidingLayout(new GridLayout(2, 1));
        l.setFoldState(TABLE_TOP);
        Container c = host(l);
        Label a = pane("a");
        Label b = pane("b");
        c.add(a).add(b);
        c.layoutContainer();
        assertBounds(a, 0, 0, 400, 140);
        assertBounds(b, 0, 160, 400, 140);
    }

    @FormTest
    void avoidingLayoutNeverLeavesAChildUnderTheHinge() {
        FoldAvoidingLayout l = new FoldAvoidingLayout(new GridLayout(2, 3));
        l.setFoldState(BOOK);
        Container c = host(l);
        for (int i = 0; i < 6; i++) {
            c.add(pane("t" + i));
        }
        c.layoutContainer();
        for (int i = 0; i < 6; i++) {
            Component t = c.getComponentAt(i);
            boolean clear = t.getX() + t.getWidth() <= 190 || t.getX() >= 210;
            assertTrue(clear, "tile " + i + " at " + t.getX() + "+" + t.getWidth() + " overlaps the hinge");
        }
    }

    @FormTest
    void avoidingLayoutSplitsAtTheMiddleOfThePaddedArea() {
        FoldAvoidingLayout l = new FoldAvoidingLayout(new GridLayout(1, 2));
        l.setFoldState(BOOK);
        Container c = host(l);
        c.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_PIXELS);
        c.getAllStyles().setPadding(0, 0, 20, 0);
        Label a = pane("a");
        Label b = pane("b");
        c.add(a).add(b);
        c.layoutContainer();
        assertTrue(a.getX() + a.getWidth() <= 190);
        assertTrue(b.getX() >= 210);
        assertTrue(a.getX() >= 20, "left padding is kept");
    }

    @FormTest
    void avoidingLayoutLeavesTheDelegateAloneWithoutAFold() {
        FoldAvoidingLayout l = new FoldAvoidingLayout(new GridLayout(1, 2));
        l.setFoldState(FoldState.NONE);
        Container c = host(l);
        Label a = pane("a");
        Label b = pane("b");
        c.add(a).add(b);
        c.layoutContainer();
        assertBounds(a, 0, 0, 200, 300);
        assertBounds(b, 200, 0, 200, 300);
    }
}
