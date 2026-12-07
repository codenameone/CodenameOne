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
package com.codename1.ui;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.FoldLayout;
import com.codename1.ui.layouts.Layout;

import static org.junit.jupiter.api.Assertions.*;

class FormFoldBehaviorTest extends UITestBase {
    private static final class CountingForm extends Form {
        int foldCalls;

        CountingForm(Layout l) {
            super("Fold", l);
        }

        @Override
        protected void onFoldChanged(FoldState fold) {
            foldCalls++;
        }
    }

    private static CountingForm showFoldForm(FoldLayout fl, Label p, Label s) {
        CountingForm f = new CountingForm(fl);
        f.add(FoldLayout.PRIMARY, p).add(FoldLayout.SECONDARY, s);
        f.show();
        DisplayTest.flushEdt();
        return f;
    }

    /// A vertical hinge 20 pixels wide down the middle of the display.
    private void openBook() {
        int w = Display.getInstance().getDisplayWidth();
        int h = Display.getInstance().getDisplayHeight();
        implementation.setFold(DevicePosture.POSTURE_HALF_OPENED, DevicePosture.FOLD_ORIENTATION_VERTICAL,
                new Rectangle(w / 2 - 10, 0, 20, h));
    }

    private static void firePosture() {
        Display.getInstance().postureChanged();
        for (int i = 0; i < 5; i++) {
            DisplayTest.flushEdt();
        }
    }

    @FormTest
    void revalidatingLayoutRelaysOutAcrossTheHinge() {
        FoldLayout fl = new FoldLayout();
        fl.setFoldBehavior(Layout.FOLD_REVALIDATE);
        Label p = new Label("p");
        Label s = new Label("s");
        CountingForm f = showFoldForm(fl, p, s);
        assertEquals(0, s.getWidth());
        openBook();
        firePosture();
        assertEquals(1, f.foldCalls);
        int hingeRight = Display.getInstance().getDisplayWidth() / 2 + 10;
        assertTrue(s.getWidth() > 0, "secondary pane should be laid out next to the hinge");
        assertTrue(s.getAbsoluteX() >= hingeRight, "secondary pane must start past the hinge");
        assertTrue(p.getAbsoluteX() + p.getWidth() <= hingeRight - 20, "primary pane must end before the hinge");
    }

    @FormTest
    void panesFillTheFormInsteadOfScrolling() {
        FoldLayout fl = new FoldLayout();
        Label p = new Label("p");
        // Far taller than the screen: a scrolling content pane would stretch it to this height.
        p.setPreferredH(Display.getInstance().getDisplayHeight() * 3);
        Label s = new Label("s");
        CountingForm f = showFoldForm(fl, p, s);
        assertFalse(f.getContentPane().scrollableYFlag());
        assertTrue(p.getHeight() <= f.getContentPane().getHeight());
        Container cp = f.getContentPane();
        int inner = cp.getHeight() - cp.getStyle().getVerticalPadding();
        assertEquals(inner, p.getHeight() + p.getStyle().getVerticalMargins());
    }

    @FormTest
    void animatingLayoutStartsAnAnimation() {
        FoldLayout fl = new FoldLayout();
        CountingForm f = showFoldForm(fl, new Label("p"), new Label("s"));
        openBook();
        f.foldChangedInternal();
        assertEquals(1, f.foldCalls);
        assertTrue(f.getAnimationManager().isAnimating(), "a fold-aware layout animates into place");
    }

    @FormTest
    void repeatedPostureEventsWithTheSameFoldAreIgnored() {
        FoldLayout fl = new FoldLayout();
        fl.setFoldBehavior(Layout.FOLD_REVALIDATE);
        CountingForm f = showFoldForm(fl, new Label("p"), new Label("s"));
        f.foldChangedInternal();
        assertEquals(0, f.foldCalls, "nothing changed since the form was shown");
        openBook();
        f.foldChangedInternal();
        f.foldChangedInternal();
        f.foldChangedInternal();
        assertEquals(1, f.foldCalls);
    }

    @FormTest
    void ignoringLayoutsLeaveTheFormAlone() {
        CountingForm f = new CountingForm(new BorderLayout());
        Label l = new Label("x");
        f.add(BorderLayout.CENTER, l);
        f.show();
        DisplayTest.flushEdt();
        int w = l.getWidth();
        openBook();
        f.foldChangedInternal();
        assertEquals(1, f.foldCalls);
        assertFalse(f.getAnimationManager().isAnimating());
        assertEquals(w, l.getWidth());
    }

    @FormTest
    void aFormThatIsNoLongerShowingStopsListening() {
        CountingForm first = showFoldForm(new FoldLayout(), new Label("p"), new Label("s"));
        Form second = new Form("Other", new BorderLayout());
        second.show();
        DisplayTest.flushEdt();
        openBook();
        firePosture();
        assertEquals(0, first.foldCalls);
    }
}
