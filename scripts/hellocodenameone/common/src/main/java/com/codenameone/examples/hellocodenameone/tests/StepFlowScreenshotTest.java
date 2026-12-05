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

import com.codename1.components.SpanLabel;
import com.codename1.components.StepFlow;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.Layout;

/// A horizontal `StepFlow` on its second step with the first done, above a
/// vertical one whose second step is marked as an error, in light and dark.
public class StepFlowScreenshotTest extends DualAppearanceBaseTest {
    // cn1ss-skip: watchos -- captures nothing on these ports (the guard below);
    // scripts/ci/cn1ss-golden-plan.py expects a golden everywhere else.
    @Override
    public boolean runTest() {
        if (CN.isWatch()) {
            System.out.println("CN1SS:INFO:test=StepFlow status=SKIPPED reason=phone-layout-on-watch");
            skipAppearances();
            return true;
        }
        return super.runTest();
    }

    @Override
    protected String baseName() {
        return "StepFlow";
    }

    @Override
    protected Layout newLayout() {
        return new BorderLayout();
    }

    @Override
    protected void populate(Form form, String suffix) {
        StepFlow checkout = new StepFlow();
        checkout.setAnimated(false);
        checkout.addStep("Cart", null, new SpanLabel("Three items"))
                .addStep("Shipping", null, BoxLayout.encloseY(new TextField("1 Main St", "Address")))
                .addStep("Payment", null, new SpanLabel("Card ending 4242"))
                .addStep("Review", null, new SpanLabel("Total 42.00"));
        checkout.setCurrentStep(1);

        StepFlow setup = new StepFlow(true);
        setup.setAnimated(false);
        setup.addStep("Account", "Signed in", new SpanLabel("dana@example.com"))
                .addStep("Permissions", "Needs attention", new SpanLabel("Allow notifications to get order updates."))
                .addStep("Done", null, null);
        setup.setCurrentStep(1);
        setup.setError(1, true);

        Container body = BoxLayout.encloseY(checkout, setup);
        body.setScrollableY(true);
        body.setScrollVisible(false);
        form.add(BorderLayout.CENTER, body);
    }
}
