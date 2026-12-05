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
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.*;

class StepFlowTest extends UITestBase {

    private static StepFlow flow(boolean vertical) {
        StepFlow f = new StepFlow(vertical)
                .addStep("Cart", null, new Label("cart"))
                .addStep("Shipping", "Where", new Label("ship"))
                .addStep("Payment", null, new Label("pay"))
                .addStep("Review", null, new Label("review"));
        f.setAnimated(false);
        return f;
    }

    @FormTest
    void firstStepIsCurrentAndStatesFollowPosition() {
        StepFlow f = flow(false);
        assertEquals(0, f.getCurrentStep());
        assertEquals(StepFlow.CURRENT, f.getState(0));
        assertEquals(StepFlow.PENDING, f.getState(1));
        assertTrue(f.next());
        assertEquals(StepFlow.DONE, f.getState(0));
        assertEquals(StepFlow.CURRENT, f.getState(1));
    }

    @FormTest
    void validatorBlocksAndMarksError() {
        StepFlow f = flow(false);
        final boolean[] ok = {false};
        f.setStepValidator((flow, step) -> ok[0]);
        assertFalse(f.next());
        assertEquals(0, f.getCurrentStep());
        assertEquals(StepFlow.ERROR, f.getState(0));
        ok[0] = true;
        assertTrue(f.next());
        assertEquals(StepFlow.DONE, f.getState(0));
    }

    @FormTest
    void backNeverValidatesAndSkipsDisabled() {
        StepFlow f = flow(false);
        f.setStepEnabled(1, false);
        f.next();
        assertEquals(2, f.getCurrentStep());
        f.setStepValidator((flow, step) -> false);
        assertTrue(f.back());
        assertEquals(0, f.getCurrentStep());
        assertFalse(f.back());
        assertEquals(StepFlow.DISABLED, f.getState(1));
    }

    @FormTest
    void finishFiresOnLastStepAndListenersFire() {
        StepFlow f = flow(true);
        final int[] changes = {0};
        final int[] finished = {0};
        f.addStepListener(e -> changes[0]++);
        f.addFinishListener(e -> finished[0]++);
        f.setCurrentStep(3);
        assertEquals("Finish", f.getNextButton().getText());
        assertTrue(f.next());
        assertEquals(1, changes[0]);
        assertEquals(1, finished[0]);
        assertEquals(3, f.getCurrentStep());
    }

    @FormTest
    void showsCurrentBodyInBothLayouts() {
        for (boolean vertical : new boolean[]{false, true}) {
            StepFlow f = flow(vertical);
            Form form = new Form("t", new BorderLayout());
            form.add(BorderLayout.CENTER, f);
            form.show();
            f.next();
            assertNotNull(f.getStepContent(1).getParent(), "vertical=" + vertical);
            assertNull(f.getStepContent(0).getParent(), "vertical=" + vertical);
        }
    }

    @FormTest
    void unthemedPaintsNoBackground() {
        assertEquals(0, new StepFlow().getStyle().getBgTransparency() & 0xff);
    }

    @FormTest
    void verticalFlowCanBeRefilledAfterClear() {
        StepFlow f = flow(true);
        Label kept = new Label("again");
        f.clearSteps();
        f.addStep("One", null, kept).addStep("Two", null, new Label("two"));
        assertEquals(2, f.getStepCount());
        assertNotNull(kept.getParent());
        f.clearSteps();
        f.addStep("One", null, kept);
        assertEquals(1, f.getStepCount());
    }
}
