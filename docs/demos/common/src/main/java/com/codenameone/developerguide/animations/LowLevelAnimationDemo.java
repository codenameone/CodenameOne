/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codenameone.developerguide.animations;

import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.developerguide.Demo;

/**
 * Demonstrates low level animation registration.
 */
public class LowLevelAnimationDemo implements Demo {
    @Override
    public String getTitle() {
        return "Low Level Animation";
    }

    @Override
    public String getDescription() {
        return "Shows overriding animate() and registering an animation.";
    }

    @Override
    public void show(Form parent) {
        Form myForm = new Form("Low Level", BoxLayout.y());
        StatusComponent status = new StatusComponent();
        myForm.add(status);
        status.onAddedToForm(myForm);
        AnimationDemoUtil.show(myForm, parent);
    }

    private static class StatusComponent extends Label {
        private boolean userStatusPending = true;
        void onAddedToForm(Form myForm) {
            // cn1-rule: AnimatesForever - the label stays on its form, and goes when the form does
            // tag::registerAnimated[]
            myForm.registerAnimated(this);
            // end::registerAnimated[]
        }

        // tag::lowLevelAnimate[]
        private int spinValue;
        @Override
        public boolean animate() {
           if(userStatusPending) {
               spinValue++;
               super.animate();
               return true;
           }
           return super.animate();
        }
        // end::lowLevelAnimate[]
    }
}
